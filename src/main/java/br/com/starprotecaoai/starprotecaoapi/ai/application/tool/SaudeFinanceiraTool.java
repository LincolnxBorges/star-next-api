package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.financial.application.service.FinancialPositionService;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.DateRange;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.ZoneId;
import java.util.Set;

/**
 * Tool de LEITURA "como está o caixa?". A conta é do {@code FinancialPositionService} — a mesma que o
 * painel usa, não uma cópia: até este refactor esta tool repetia a aritmética do
 * {@code FinancialEntryService.summary}, e uma mudança na regra do painel deixaria a IA respondendo o
 * valor antigo ao gestor.
 *
 * <p>A agregação continua sendo a query (escopo no WHERE), nunca soma em memória sobre findAll.
 *
 * <p>Escopo só por UNIDADE (o módulo financeiro não tem agregação tenant-wide — visão do tenant é P2).
 * SELLER vê só o que passa pelos seus contratos (via contract.seller).
 *
 * <p>O resultado da tool é projetado do {@code FinancialPosition} e <b>não</b> leva os breakdowns
 * {@code byStatus}/{@code byDirection}: o payload que vai ao modelo tem contrato próprio e teto de
 * tokens, e é decisão desta tool o que atravessa.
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

    private final FinancialPositionService financialPositionService;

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

        // O escopo já vem resolvido no EffectiveScope: sellerId null = a unidade inteira.
        FinancialPosition position = financialPositionService.ofUnit(
                scope.unitId(), scope.sellerId(), new DateRange(period.start(zone), period.end(zone)));

        return new SaudeFinanceiraResult(
                period.label(),
                position.totalReceitas(),
                position.totalDespesas(),
                position.saldo(),
                position.aReceber(),
                position.vencido());
    }
}
