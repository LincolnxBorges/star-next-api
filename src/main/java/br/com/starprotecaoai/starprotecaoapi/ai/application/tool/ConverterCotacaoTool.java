package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import lombok.RequiredArgsConstructor;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

/**
 * Tool DRAFT — "a ação de dinheiro": propõe converter uma cotação APROVADA em contrato. NÃO commita: devolve
 * uma ação proposta que o humano confirma no {@code ChangeQuotationStatusDialog} → PUT status→CONVERTED no
 * endpoint já validado (que dispara {@code ContractCreationListener} + {@code ContractFinancialListener}).
 *
 * <p><b>Isolamento (fecha o IDOR):</b> carrega pelo MESMO caminho escopado do {@code QuotationService}
 * ({@code inUnit + hasId} e, para SELLER, {@code + ownedBySeller}) — NUNCA {@code findById}/{@code findByIdAndUnitId}
 * puros. Um SELLER pedindo a cotação de outro vendedor da mesma unidade cai em "não encontrei", como no
 * {@code getById}. Espelha as recusas do {@code updateStatus}: status ≠ APPROVED e cotação expirada.
 */
@Component
@RequiredArgsConstructor
public class ConverterCotacaoTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "converter_cotacao",
            "Propõe converter uma cotação APROVADA em contrato (ação de escrita: devolve um rascunho que o "
                    + "usuário confirma na tela — não executa sozinha). Use quando pedirem para converter/fechar "
                    + "uma cotação.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.DRAFT,
            4_000,
            Duration.ofSeconds(30));

    private final QuotationRepository quotationRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return ConverterCotacaoParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa associações LAZY (customer/vehicle) do agregado carregado
    public Object execute(DataScope scope, Object paramsObj) {
        ConverterCotacaoParams params = (ConverterCotacaoParams) paramsObj;

        UUID quotationId;
        try {
            quotationId = UUID.fromString(params.quotationId());
        } catch (IllegalArgumentException | NullPointerException e) {
            return ConverterCotacaoResult.refuse("Id de cotação inválido.");
        }

        Optional<Quotation> found = quotationRepository.findOne(scopedSpec(scope, quotationId));
        if (found.isEmpty()) {
            // Inexistente OU fora do escopo do solicitante (outra unidade / outro vendedor) — mesma resposta.
            return ConverterCotacaoResult.refuse("Não encontrei essa cotação no seu escopo.");
        }

        Quotation quotation = found.get();
        if (quotation.getStatus() != QuotationStatus.APPROVED) {
            return ConverterCotacaoResult.refuse(
                    "Só cotações aprovadas podem virar contrato. Esta está " + quotation.getStatus() + ".");
        }
        if (quotation.getExpiresAt() != null && quotation.getExpiresAt().isBefore(OffsetDateTime.now())) {
            return ConverterCotacaoResult.refuse("Cotação expirada; refaça a cotação para converter.");
        }

        return ConverterCotacaoResult.draft(new ConverterCotacaoResult.Draft(
                "convert_quotation",
                quotation.getId().toString(),
                quotation.getCustomer().getName(),
                quotation.getVehicle().getPlate(),
                quotation.getMonthlyFee(),
                quotation.getAdhesionFeeDiscounted(),
                "ChangeQuotationStatusDialog"));
    }

    /** inUnit + hasId, e — para SELLER — ownedBySeller: idêntico ao findQuotationScopedOrThrow do service. */
    private Specification<Quotation> scopedSpec(DataScope scope, UUID quotationId) {
        Specification<Quotation> spec = DataScopeSpecs.<Quotation>inUnit(scope.unitId())
                .and(DataScopeSpecs.hasId(quotationId));
        if (scope.isSellerScoped()) {
            spec = spec.and(DataScopeSpecs.ownedBySeller(scope.sellerId()));
        }
        return spec;
    }
}
