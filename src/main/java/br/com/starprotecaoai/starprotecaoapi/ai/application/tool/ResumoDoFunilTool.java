package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tool de LEITURA (a primeira, de fumaça): "como está meu funil?". Reuso quase puro das agregações
 * já escopadas do dashboard — a query GROUP BY carrega o {@code sellerId}/{@code unitId}/{@code tenantId}
 * no WHERE (nunca soma em memória). O escopo SELLER (só o próprio funil) já existe no repositório.
 */
@Component
@RequiredArgsConstructor
public class ResumoDoFunilTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "resumo_do_funil",
            "Resumo do funil de cotações no período: contagem por status (pendente/aprovada/rejeitada/"
                    + "expirada/convertida) e taxa de conversão. Use para 'como está meu funil?'.",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT, ScopeKind.TENANT),
            ToolNature.READ,
            8_000,
            java.time.Duration.ofSeconds(30));

    private final QuotationRepository quotationRepository;

    /** Fuso de negócio — mesma propriedade do {@code DashboardService} para casar as janelas. */
    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return ResumoDoFunilParams.class;
    }

    @Override
    public Object execute(EffectiveScope scope, Object paramsObj) {
        ResumoDoFunilParams params = (ResumoDoFunilParams) paramsObj;
        Period period = Period.parse(params.period());
        ZoneId zone = ZoneId.of(businessZone);
        OffsetDateTime start = period.start(zone);
        OffsetDateTime end = period.end(zone);

        // Roteamento por escopo: SELLER → próprio funil > UNIT → unidade > TENANT → todas as unidades.
        List<Object[]> rows;
        if (scope.isSellerScoped()) {
            rows = quotationRepository.countGroupedByStatusForSellerInPeriod(scope.sellerId(), start, end);
        } else if (scope.scopeKind() == ScopeKind.UNIT) {
            rows = quotationRepository.countGroupedByStatusForUnitInPeriod(scope.unitId(), start, end);
        } else {
            rows = quotationRepository.countGroupedByStatusForTenantInPeriod(scope.tenantId(), start, end);
        }

        return toFunnelResult(period.label(), rows);
    }

    /** Preenche zeros em ordem de enum e computa a taxa de conversão — espelha {@code DashboardService}. */
    private FunnelResult toFunnelResult(String periodLabel, List<Object[]> rows) {
        Map<QuotationStatus, Long> counts = new EnumMap<>(QuotationStatus.class);
        for (Object[] row : rows) {
            counts.put((QuotationStatus) row[0], (Long) row[1]);
        }

        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (QuotationStatus status : QuotationStatus.values()) {
            long count = counts.getOrDefault(status, 0L);
            byStatus.put(status.name(), count);
            total += count;
        }

        double conversionRate = total > 0
                ? Math.round(byStatus.getOrDefault(QuotationStatus.CONVERTED.name(), 0L) * 10000.0 / total) / 100.0
                : 0.0;

        return new FunnelResult(periodLabel, total, byStatus, conversionRate);
    }

    /** Janela meio-aberta [start, end) por período no fuso de negócio. */
    private enum Period {
        HOJE("hoje"),
        SEMANA("semana"),
        MES("mes");

        private final String label;

        Period(String label) {
            this.label = label;
        }

        String label() {
            return label;
        }

        static Period parse(String raw) {
            if (raw == null) {
                return SEMANA;
            }
            return switch (raw.trim().toLowerCase()) {
                case "hoje" -> HOJE;
                case "mes", "mês" -> MES;
                default -> SEMANA;
            };
        }

        OffsetDateTime start(ZoneId zone) {
            LocalDate today = LocalDate.now(zone);
            return switch (this) {
                case HOJE -> today.atStartOfDay(zone).toOffsetDateTime();
                case SEMANA -> today.minusDays(6).atStartOfDay(zone).toOffsetDateTime();
                case MES -> YearMonth.now(zone).atDay(1).atStartOfDay(zone).toOffsetDateTime();
            };
        }

        OffsetDateTime end(ZoneId zone) {
            LocalDate today = LocalDate.now(zone);
            return switch (this) {
                case HOJE, SEMANA -> today.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
                case MES -> YearMonth.now(zone).plusMonths(1).atDay(1).atStartOfDay(zone).toOffsetDateTime();
            };
        }
    }
}
