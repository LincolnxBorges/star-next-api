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
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tool de LEITURA "abre o contrato 2026-0147", "me leva pro sinistro do João". RESOLVE uma referência
 * (nº de contrato/sinistro, UUID ou nome de associado) num id estável; a NAVEGAÇÃO é no front (as rotas
 * TanStack não são conhecidas aqui). Sem mutação. Ambíguo (nome com vários matches) → devolve opções.
 *
 * <p><b>Isolamento:</b> tudo escopado por unidade; para SELLER, contrato/cotação/sinistro são adicionalmente
 * restritos à posse (own seller / via contrato) — se o registro existe mas é de outro vendedor, responde
 * "não encontrei" (não vaza existência). {@code customer} é resolvido por unidade (carteira compartilhada).
 */
@Component
@RequiredArgsConstructor
public class NavegarTool implements AiTool {

    private static final int MAX_OPTIONS = 8;
    private static final Set<String> TARGETS = Set.of("contract", "quotation", "sinistro", "customer");

    private static final AiToolSpec SPEC = new AiToolSpec(
            "navegar",
            "Resolve uma referência para o front abrir a tela certa (não muta nada). Parâmetro target: "
                    + "contract | quotation | sinistro | customer. Parâmetro ref: nº de contrato (YYYY-NNNN), "
                    + "nº de sinistro (SIN-YYYY-NNNN), id, ou nome do associado. Use para 'abre o contrato X', "
                    + "'me leva pro sinistro Y', 'abre o cadastro do fulano'. Não abre a tela sozinha: o chat mostra "
                    + "um botão para o usuário abrir.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            4_000,
            java.time.Duration.ofSeconds(30));

    private final ContractRepository contractRepository;
    private final QuotationRepository quotationRepository;
    private final SinistroRepository sinistroRepository;
    private final CustomerRepository customerRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return NavegarParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa seller/customer (LAZY) para checar posse e montar rótulo
    public Object execute(DataScope scope, Object paramsObj) {
        NavegarParams params = (NavegarParams) paramsObj;
        String target = params.target() == null ? "" : params.target().trim().toLowerCase();
        String ref = params.ref() == null ? "" : params.ref().trim();

        if (!TARGETS.contains(target)) {
            return NavegarResult.notFound("Não sei abrir isso. Posso navegar para: contrato, cotação, sinistro ou associado.");
        }
        if (ref.isBlank()) {
            return NavegarResult.notFound("Diga qual registro abrir (número, id ou nome).");
        }

        return switch (target) {
            case "contract" -> resolveContract(scope, ref);
            case "quotation" -> resolveQuotation(scope, ref);
            case "sinistro" -> resolveSinistro(scope, ref);
            default -> resolveCustomer(scope, ref);
        };
    }

    private NavegarResult resolveContract(DataScope scope, String ref) {
        UUID id = parseUuid(ref);
        Optional<Contract> found = id != null
                ? contractRepository.findByIdAndUnitId(id, scope.unitId())
                : contractRepository.findByContractNumberAndUnitId(ref, scope.unitId());
        if (found.isEmpty() || outOfSellerScope(scope, sellerId(found.get().getSeller()))) {
            return NavegarResult.notFound("Não encontrei o contrato \"" + ref + "\" no seu escopo.");
        }
        Contract c = found.get();
        return NavegarResult.resolved("contract", c.getId().toString(), "Contrato " + c.getContractNumber());
    }

    private NavegarResult resolveQuotation(DataScope scope, String ref) {
        UUID id = parseUuid(ref);
        if (id == null) {
            // Cotação não tem número humano; nome mapeia a várias. Redireciona para o caminho certo.
            return NavegarResult.notFound("Cotação abre por id. Para achar pelo nome, use o histórico do associado.");
        }
        Specification<Quotation> spec = DataScopeSpecs.<Quotation>inUnit(scope.unitId())
                .and(DataScopeSpecs.hasId(id));
        if (scope.isSellerScoped()) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(scope.sellerId()));
        }
        Optional<Quotation> found = quotationRepository.findOne(spec);
        if (found.isEmpty()) {
            return NavegarResult.notFound("Não encontrei essa cotação no seu escopo.");
        }
        Quotation q = found.get();
        return NavegarResult.resolved("quotation", q.getId().toString(), "Cotação de " + q.getCustomer().getName());
    }

    private NavegarResult resolveSinistro(DataScope scope, String ref) {
        UUID id = parseUuid(ref);
        Optional<Sinistro> found = id != null
                ? sinistroRepository.findByIdAndUnitId(id, scope.unitId())
                : sinistroRepository.findByClaimNumberAndUnitId(ref, scope.unitId());
        if (found.isEmpty()) {
            return NavegarResult.notFound("Não encontrei o sinistro \"" + ref + "\" no seu escopo.");
        }
        Sinistro s = found.get();
        UUID owner = s.getContract() != null ? sellerId(s.getContract().getSeller()) : null;
        if (outOfSellerScope(scope, owner)) {
            return NavegarResult.notFound("Não encontrei o sinistro \"" + ref + "\" no seu escopo.");
        }
        return NavegarResult.resolved("sinistro", s.getId().toString(), "Sinistro " + s.getClaimNumber());
    }

    private NavegarResult resolveCustomer(DataScope scope, String ref) {
        UUID id = parseUuid(ref);
        if (id != null) {
            Optional<Customer> byId = customerRepository.findByIdAndUnitId(id, scope.unitId())
                    .filter(c -> c.getDeletedAt() == null);
            return byId.map(c -> NavegarResult.resolved("customer", c.getId().toString(), c.getName()))
                    .orElseGet(() -> NavegarResult.notFound("Não encontrei esse associado no seu escopo."));
        }

        // Carteira compartilhada: associado resolvido por unidade (sem filtro de vendedor).
        Page<Customer> matches = customerRepository.searchByUnitId(
                scope.unitId(), ref, PageRequest.of(0, MAX_OPTIONS + 1));
        List<Customer> candidates = matches.getContent().stream()
                .filter(c -> c.getDeletedAt() == null)
                .toList();
        if (candidates.isEmpty()) {
            return NavegarResult.notFound("Não encontrei associado com \"" + ref + "\" no seu escopo.");
        }
        if (candidates.size() == 1) {
            Customer c = candidates.get(0);
            return NavegarResult.resolved("customer", c.getId().toString(), c.getName());
        }
        List<NavegarResult.Option> options = candidates.stream()
                .limit(MAX_OPTIONS)
                .map(c -> new NavegarResult.Option(c.getId().toString(),
                        c.getCpf() != null ? c.getName() + " (" + c.getCpf() + ")" : c.getName()))
                .toList();
        return NavegarResult.disambiguation("customer", options);
    }

    /** true quando o solicitante é SELLER e o registro NÃO é dele — trata como inexistente (não vaza existência). */
    private static boolean outOfSellerScope(DataScope scope, UUID ownerSellerId) {
        return scope.isSellerScoped() && !scope.sellerId().equals(ownerSellerId);
    }

    private static UUID sellerId(Seller seller) {
        return seller != null ? seller.getId() : null;
    }

    private static UUID parseUuid(String ref) {
        try {
            return UUID.fromString(ref);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}
