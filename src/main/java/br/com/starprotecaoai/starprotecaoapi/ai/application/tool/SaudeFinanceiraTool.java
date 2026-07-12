package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.Duration;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.util.List;
import java.util.Set;

/**
 * Tool de LEITURA "como está o caixa?". Reuso das agregações escopadas do módulo financeiro
 * ({@code aggregateByUnit}/{@code aggregateByUnitAndSeller}) — a agregação é a query (escopo no WHERE),
 * nunca soma em memória sobre findAll. Replica a aritmética do {@code FinancialEntryService.summary}
 * (recebido = RECEITA+PAGO; a receber = RECEITA+PENDENTE/VENCIDO; vencido = RECEITA+VENCIDO; CANCELADO fora).
 *
 * <p>Escopo só por UNIDADE (o módulo financeiro não tem agregação tenant-wide — visão do tenant é P2).
 * SELLER vê só o que passa pelos seus contratos ({@code aggregateByUnitAndSeller} via contract.seller).
 */
@Component
@RequiredArgsConstructor
public class SaudeFinanceiraTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "saude_financeira",
            "Saúde financeira da unidade no período, agrupada pelo VENCIMENTO (dueDate): recebido (lançamentos "
                    + "de receita já pagos com vencimento no período), a receber (pendentes+vencidos) e vencido. "
                    + "Use para 'como está o caixa do mês?', 'quanto tenho a receber?', 'quanto está vencido?'. "
                    + "Parâmetro period aceita: " + AiPeriod.ACCEPTED + " (default mes = paridade com o painel).",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            4_000,
            Duration.ofSeconds(30));

    private final FinancialEntryRepository financialEntryRepository;

    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return SaudeFinanceiraParams.class;
    }

    @Override
    public Object execute(EffectiveScope scope, Object paramsObj) {
        SaudeFinanceiraParams params = (SaudeFinanceiraParams) paramsObj;
        AiPeriod period = AiPeriod.parse(params.period(), AiPeriod.MES);
        ZoneId zone = ZoneId.of(businessZone);
        OffsetDateTime start = period.start(zone);
        OffsetDateTime end = period.end(zone);

        // Linhas [status, direction, sum(amount), count] já escopadas na query.
        List<Object[]> rows = scope.isSellerScoped()
                ? financialEntryRepository.aggregateByUnitAndSeller(scope.unitId(), scope.sellerId(), start, end)
                : financialEntryRepository.aggregateByUnit(scope.unitId(), start, end);

        BigDecimal totalReceitas = BigDecimal.ZERO;
        BigDecimal totalDespesas = BigDecimal.ZERO;
        BigDecimal aReceber = BigDecimal.ZERO;
        BigDecimal vencido = BigDecimal.ZERO;

        for (Object[] row : rows) {
            FinancialEntryStatus status = (FinancialEntryStatus) row[0];
            FinancialDirection direction = (FinancialDirection) row[1];
            BigDecimal sum = toBigDecimal(row[2]);
            if (status == FinancialEntryStatus.CANCELADO) {
                continue;
            }
            if (direction == FinancialDirection.RECEITA) {
                if (status == FinancialEntryStatus.PAGO) {
                    totalReceitas = totalReceitas.add(sum);
                }
                if (status == FinancialEntryStatus.PENDENTE || status == FinancialEntryStatus.VENCIDO) {
                    aReceber = aReceber.add(sum);
                }
                if (status == FinancialEntryStatus.VENCIDO) {
                    vencido = vencido.add(sum);
                }
            } else if (direction == FinancialDirection.DESPESA && status == FinancialEntryStatus.PAGO) {
                totalDespesas = totalDespesas.add(sum);
            }
        }

        return new SaudeFinanceiraResult(period.label(), totalReceitas, totalDespesas,
                totalReceitas.subtract(totalDespesas), aReceber, vencido);
    }

    private static BigDecimal toBigDecimal(Object value) {
        if (value instanceof BigDecimal bd) {
            return bd;
        }
        return value == null ? BigDecimal.ZERO : new BigDecimal(value.toString());
    }
}
