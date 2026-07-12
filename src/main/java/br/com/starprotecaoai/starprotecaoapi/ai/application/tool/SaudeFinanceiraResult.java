package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;

/**
 * Saúde financeira da unidade no período. Mesma semântica do {@code FinancialSummaryResponse} do módulo
 * financeiro (recebido/a receber/vencido), enxuta para narração. Números vêm do JSON (render determinístico).
 *
 * @param period         rótulo do período (hoje/semana/mes)
 * @param totalReceitas  receitas já PAGAS no período
 * @param totalDespesas  despesas já PAGAS no período
 * @param saldo          totalReceitas − totalDespesas
 * @param aReceber       receitas PENDENTE + VENCIDO (ainda não recebidas)
 * @param vencido        receitas VENCIDAS (inadimplência)
 */
public record SaudeFinanceiraResult(
        String period,
        BigDecimal totalReceitas,
        BigDecimal totalDespesas,
        BigDecimal saldo,
        BigDecimal aReceber,
        BigDecimal vencido
) {
}
