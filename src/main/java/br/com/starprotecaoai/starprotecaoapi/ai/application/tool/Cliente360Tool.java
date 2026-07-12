package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Sort;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Set;

/**
 * Tool de LEITURA "me mostra o histórico do associado João" — a única leitura cross-entidade (cotações +
 * contratos + sinistros + posição financeira) que a UI não faz numa tela só. Resolve o cliente por nome/CPF/
 * telefone; <b>se o termo casar vários, devolve candidatos para desambiguar</b> (não escolhe sozinha).
 *
 * <p><b>Isolamento:</b> o cliente é resolvido por unidade (carteira compartilhada — {@code searchByUnitId}); os
 * registros agregados são escopados como nas listagens de cada módulo: {@code inUnit + withCustomerId} e, para
 * SELLER, {@code ownedBySeller} (cotação/contrato têm seller direto) / {@code ownedBySellerViaContract} (sinistro
 * e financeiro via contrato). Um SELLER vê o cadastro do associado, mas só os registros dele — least-privilege,
 * idêntico ao que QuotationService/SinistroService/FinancialEntryService já aplicam.
 */
@Component
@RequiredArgsConstructor
public class Cliente360Tool implements AiTool {

    private static final int MAX_CANDIDATES = 8;
    private static final int MAX_PER_LIST = 20;

    private static final AiToolSpec SPEC = new AiToolSpec(
            "cliente_360",
            "Histórico consolidado de um associado: cadastro + cotações + contratos + sinistros + posição "
                    + "financeira (recebido/a receber/vencido). Use para 'me mostra o histórico do João', 'situação "
                    + "do cliente CPF X', 'o que o fulano tem comigo?'. Se o termo casar vários associados, devolve "
                    + "candidatos para você pedir qual — não escolha sozinho.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            12_000,
            java.time.Duration.ofSeconds(30));

    private final CustomerRepository customerRepository;
    private final QuotationRepository quotationRepository;
    private final ContractRepository contractRepository;
    private final SinistroRepository sinistroRepository;
    private final FinancialEntryRepository financialEntryRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return Cliente360Params.class;
    }

    @Override
    @Transactional(readOnly = true) // várias queries num retrato consistente; refs usam só colunas próprias (sem LAZY)
    public Object execute(EffectiveScope scope, Object paramsObj) {
        Cliente360Params params = (Cliente360Params) paramsObj;
        String query = params.query() == null ? "" : params.query().trim();
        if (query.isBlank()) {
            return Cliente360Result.notFound("Diga o nome, CPF ou telefone do associado que você quer consultar.");
        }

        // Resolução por unidade (carteira compartilhada); exclui soft-deleted. MAX+1 só para o texto do "há mais".
        Page<Customer> matches = customerRepository.searchByUnitId(
                scope.unitId(), query, PageRequest.of(0, MAX_CANDIDATES + 1));
        List<Customer> candidates = matches.getContent().stream()
                .filter(c -> c.getDeletedAt() == null)
                .toList();

        if (candidates.isEmpty()) {
            return Cliente360Result.notFound("Não encontrei associado com \"" + query + "\" no seu escopo.");
        }
        if (candidates.size() > 1) {
            List<Cliente360Result.Candidate> options = candidates.stream()
                    .limit(MAX_CANDIDATES)
                    .map(c -> new Cliente360Result.Candidate(
                            c.getId().toString(), c.getName(), c.getCpf(), c.getPhone()))
                    .toList();
            return Cliente360Result.disambiguation(options);
        }

        return Cliente360Result.ok(build360(scope, candidates.get(0)));
    }

    private Cliente360Result.Customer360 build360(EffectiveScope scope, Customer customer) {
        Sort recent = Sort.by(Sort.Direction.DESC, "createdAt");
        PageRequest limit = PageRequest.of(0, MAX_PER_LIST, recent);

        List<Quotation> quotations = quotationRepository.findAll(
                scopedSpec(scope, DataScopeSpecs.ownedBySeller(scope.sellerId()), customer.getId()), limit).getContent();
        List<Contract> contracts = contractRepository.findAll(
                scopedSpec(scope, DataScopeSpecs.ownedBySeller(scope.sellerId()), customer.getId()), limit).getContent();
        List<Sinistro> sinistros = sinistroRepository.findAll(
                scopedSpec(scope, DataScopeSpecs.ownedBySellerViaContract(scope.sellerId()), customer.getId()), limit)
                .getContent();

        List<Cliente360Result.QuotationRef> quotationRefs = quotations.stream()
                .map(q -> new Cliente360Result.QuotationRef(
                        q.getId().toString(), q.getStatus().name(), q.getCreatedAt()))
                .toList();
        List<Cliente360Result.ContractRef> contractRefs = contracts.stream()
                .map(c -> new Cliente360Result.ContractRef(
                        c.getId().toString(), c.getContractNumber(), c.getStatus().name()))
                .toList();
        List<Cliente360Result.SinistroRef> sinistroRefs = sinistros.stream()
                .map(s -> new Cliente360Result.SinistroRef(
                        s.getId().toString(), s.getClaimNumber(), s.getStatus().name()))
                .toList();

        Cliente360Result.FinancialPosition financeiro = financialPosition(scope, customer.getId());
        OffsetDateTime ultimaInteracao = ultimaInteracao(customer, quotations, contracts, sinistros);

        return new Cliente360Result.Customer360(
                customer.getId().toString(),
                customer.getName(),
                customer.getEmail(),
                customer.getPhone(),
                customer.getCpf(),
                quotationRefs,
                contractRefs,
                sinistroRefs,
                financeiro,
                ultimaInteracao);
    }

    /** inUnit + withCustomerId, e — só para SELLER — o filtro de posse (own seller / via contract). */
    private <T> Specification<T> scopedSpec(EffectiveScope scope, Specification<T> ownedBy, java.util.UUID customerId) {
        Specification<T> spec = DataScopeSpecs.<T>inUnit(scope.unitId())
                .and(DataScopeSpecs.withCustomerId(customerId));
        if (scope.isSellerScoped()) {
            spec = spec.and(ownedBy);
        }
        return spec;
    }

    /** Posição financeira acumulada do associado; mesma aritmética do summary (recebido/a receber/vencido). */
    private Cliente360Result.FinancialPosition financialPosition(EffectiveScope scope, java.util.UUID customerId) {
        List<Object[]> rows = scope.isSellerScoped()
                ? financialEntryRepository.aggregateByCustomerAndSeller(scope.unitId(), customerId, scope.sellerId())
                : financialEntryRepository.aggregateByCustomer(scope.unitId(), customerId);

        BigDecimal recebido = BigDecimal.ZERO;
        BigDecimal aReceber = BigDecimal.ZERO;
        BigDecimal vencido = BigDecimal.ZERO;
        for (Object[] row : rows) {
            FinancialEntryStatus status = (FinancialEntryStatus) row[0];
            FinancialDirection direction = (FinancialDirection) row[1];
            BigDecimal sum = toBigDecimal(row[2]);
            if (direction != FinancialDirection.RECEITA || status == FinancialEntryStatus.CANCELADO) {
                continue;
            }
            if (status == FinancialEntryStatus.PAGO) {
                recebido = recebido.add(sum);
            }
            if (status == FinancialEntryStatus.PENDENTE || status == FinancialEntryStatus.VENCIDO) {
                aReceber = aReceber.add(sum);
            }
            if (status == FinancialEntryStatus.VENCIDO) {
                vencido = vencido.add(sum);
            }
        }
        return new Cliente360Result.FinancialPosition(recebido, aReceber, vencido);
    }

    private OffsetDateTime ultimaInteracao(Customer customer, List<Quotation> quotations,
                                           List<Contract> contracts, List<Sinistro> sinistros) {
        List<OffsetDateTime> dates = new ArrayList<>();
        dates.add(customer.getCreatedAt());
        quotations.forEach(q -> dates.add(q.getCreatedAt()));
        contracts.forEach(c -> dates.add(c.getCreatedAt()));
        sinistros.forEach(s -> dates.add(s.getCreatedAt()));
        return dates.stream().filter(java.util.Objects::nonNull).max(Comparator.naturalOrder()).orElse(null);
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
