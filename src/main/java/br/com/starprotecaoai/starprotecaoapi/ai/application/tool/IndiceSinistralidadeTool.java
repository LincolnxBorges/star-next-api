package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.Set;

/**
 * Tool de LEITURA do KPI existencial: sinistralidade = sinistros pagos no período / receita mensal contratada.
 * Numerador de {@code SinistroRepository} (sinistros PAGO por paidAt, escopado por unidade); denominador de
 * {@code ContractRepository} (mensalidades dos contratos ATIVOS da unidade). Ambas as agregações são SQL,
 * escopadas por {@code unit.id} — nunca soma em memória. Gestão apenas (SELLER não vê sinistralidade).
 */
@Component
@RequiredArgsConstructor
public class IndiceSinistralidadeTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "indice_de_sinistralidade",
            "Índice de sinistralidade da unidade: total pago em sinistros no período sobre a receita mensal "
                    + "contratada (mensalidades dos contratos ativos), em %. O KPI que decide se o rateio "
                    + "mutualista fecha. Use para 'como está minha sinistralidade?', 'quanto paguei de sinistro?'. "
                    + "Parâmetro period aceita: " + AiPeriod.ACCEPTED + " (default mes = sinistralidade mensal).",
            Set.of("OWNER", "ADMIN", "MANAGER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            2_000,
            Duration.ofSeconds(30));

    private final SinistroRepository sinistroRepository;
    private final ContractRepository contractRepository;

    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return IndiceSinistralidadeParams.class;
    }

    @Override
    public Object execute(EffectiveScope scope, Object paramsObj) {
        IndiceSinistralidadeParams params = (IndiceSinistralidadeParams) paramsObj;
        AiPeriod period = AiPeriod.parse(params.period(), AiPeriod.MES);
        ZoneId zone = ZoneId.of(businessZone);
        OffsetDateTime start = period.start(zone);
        OffsetDateTime end = period.end(zone);

        BigDecimal sinistrosPagos = nz(sinistroRepository
                .sumApprovedAmountPaidForUnitInPeriod(scope.unitId(), start, end));
        BigDecimal receitaContratada = nz(contractRepository
                .sumContractedMonthlyRevenueForUnit(scope.unitId()));

        BigDecimal indicePercentual = receitaContratada.signum() > 0
                ? sinistrosPagos.multiply(BigDecimal.valueOf(100)).divide(receitaContratada, 2, RoundingMode.HALF_UP)
                : BigDecimal.ZERO;

        return new IndiceSinistralidadeResult(period.label(), sinistrosPagos, receitaContratada, indicePercentual);
    }

    private static BigDecimal nz(BigDecimal value) {
        return value == null ? BigDecimal.ZERO : value;
    }
}
