package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.service.FinancialPositionService;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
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

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.regex.Pattern;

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
 *
 * <p><b>Resolução</b>, em ordem: {@code customerId} (exato — o seletor do front reenvia o candidato escolhido;
 * por CPF/telefone/nome dava loop quando dois cadastros dividem telefone e não têm CPF) → {@code query} com
 * cara de nº de contrato ({@code YYYY-NNNN}): o associado é o dono do contrato, desde que o contrato esteja no
 * escopo (SELLER só o próprio) → busca LIKE por nome/CPF/telefone/e-mail. Um nº de contrato que não resolve
 * cai na busca LIKE: telefone "9999-1234" tem o mesmo formato, e contrato de outro vendedor responde como
 * inexistente (não vaza existência).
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
                    + "do cliente CPF X', 'o que o fulano tem comigo?', 'esse contrato tem sinistro?'. Parâmetro query: "
                    + "nome, CPF, telefone ou nº de contrato (YYYY-NNNN) — cada sinistro vem com o nº do contrato "
                    + "dele. Parâmetro customerId: id de um candidato já devolvido (use quando o usuário escolher "
                    + "um). Se o termo casar vários associados, devolve candidatos para você pedir qual — não "
                    + "escolha sozinho.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            12_000,
            java.time.Duration.ofSeconds(30));

    private static final Pattern CONTRACT_NUMBER = Pattern.compile("\\d{4}-\\d{4,}");

    private final CustomerRepository customerRepository;
    private final QuotationRepository quotationRepository;
    private final ContractRepository contractRepository;
    private final SinistroRepository sinistroRepository;
    private final FinancialPositionService financialPositionService;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return Cliente360Params.class;
    }

    @Override
    @Transactional(readOnly = true) // várias queries num retrato consistente; o nº do contrato do sinistro é LAZY
    public Object execute(DataScope scope, Object paramsObj) {
        Cliente360Params params = (Cliente360Params) paramsObj;
        String customerId = params.customerId() == null ? "" : params.customerId().trim();
        if (!customerId.isEmpty()) {
            return byCustomerId(scope, customerId);
        }

        String query = params.query() == null ? "" : params.query().trim();
        if (query.isBlank()) {
            return Cliente360Result.notFound(
                    "Diga o nome, CPF, telefone ou nº de contrato do associado que você quer consultar.");
        }

        if (CONTRACT_NUMBER.matcher(query).matches()) {
            Optional<Customer> owner = ownerOfContract(scope, query);
            if (owner.isPresent()) {
                return Cliente360Result.ok(build360(scope, owner.get()));
            }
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

    private Cliente360Result byCustomerId(DataScope scope, String raw) {
        UUID id;
        try {
            id = UUID.fromString(raw);
        } catch (IllegalArgumentException e) {
            return Cliente360Result.notFound("Id de associado inválido.");
        }
        // Carteira compartilhada: o cadastro é resolvido por unidade, como na busca por termo.
        return customerRepository.findByIdAndUnitId(id, scope.unitId())
                .filter(c -> c.getDeletedAt() == null)
                .map(c -> Cliente360Result.ok(build360(scope, c)))
                .orElseGet(() -> Cliente360Result.notFound("Não encontrei esse associado no seu escopo."));
    }

    /** Dono do contrato, se o contrato está no escopo — SELLER só enxerga contrato próprio (como o navegar). */
    private Optional<Customer> ownerOfContract(DataScope scope, String contractNumber) {
        return contractRepository.findByContractNumberAndUnitId(contractNumber, scope.unitId())
                .filter(c -> !scope.isSellerScoped()
                        || (c.getSeller() != null && scope.sellerId().equals(c.getSeller().getId())))
                .map(Contract::getCustomer)
                .filter(c -> c.getDeletedAt() == null);
    }

    private Cliente360Result.Customer360 build360(DataScope scope, Customer customer) {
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
                        s.getId().toString(), s.getClaimNumber(), s.getStatus().name(),
                        s.getContract() != null ? s.getContract().getContractNumber() : null))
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
    private <T> Specification<T> scopedSpec(DataScope scope, Specification<T> ownedBy, UUID customerId) {
        Specification<T> spec = DataScopeSpecs.<T>inUnit(scope.unitId())
                .and(DataScopeSpecs.withCustomerId(customerId));
        if (scope.isSellerScoped()) {
            spec = spec.and(ownedBy);
        }
        return spec;
    }

    /**
     * Posição financeira acumulada do associado, do {@code FinancialPositionService} — a mesma conta do
     * painel, não uma cópia dela (era a terceira cópia da aritmética antes deste refactor).
     *
     * <p>Só o lado RECEITA atravessa: no retrato de um associado, "recebido/a receber/vencido" é o que
     * ele deve à operadora. As despesas da unidade não são dele.
     */
    private Cliente360Result.FinancialPosition financialPosition(DataScope scope, UUID customerId) {
        FinancialPosition position = financialPositionService.ofCustomer(scope, customerId);

        return new Cliente360Result.FinancialPosition(
                position.totalReceitas(), position.aReceber(), position.vencido());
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
}
