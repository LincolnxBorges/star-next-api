package br.com.starprotecaoai.starprotecaoapi.financial.domain;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;

import java.math.BigDecimal;
import java.util.Map;

/**
 * Posição financeira de um escopo — os totais que o painel, a tool {@code saude_financeira} e a tool
 * {@code cliente_360} contam ao associado, à unidade ou à operadora.
 *
 * <p>Valor de domínio, não DTO: não tem anotação de serialização e não é o formato de nenhuma resposta.
 * Os DTOs de borda ({@code FinancialSummaryResponse}, {@code SaudeFinanceiraResult},
 * {@code Cliente360Result.FinancialPosition}) continuam existindo e projetam daqui o que cada um
 * publica — o {@code saude_financeira}, por exemplo, não leva os breakdowns por causa do orçamento de
 * tokens da tool.
 *
 * <p><b>Definições</b> (as mesmas em todos os callers, que antes as repetiam):
 * <ul>
 *   <li>{@code totalReceitas} — RECEITA já PAGA</li>
 *   <li>{@code totalDespesas} — DESPESA já PAGA</li>
 *   <li>{@code aReceber} — RECEITA PENDENTE + VENCIDA</li>
 *   <li>{@code vencido} — RECEITA VENCIDA (a inadimplência)</li>
 *   <li>{@code byStatus} — soma por status, <b>incluindo</b> CANCELADO</li>
 *   <li>{@code byDirection} — soma por direção, <b>excluindo</b> CANCELADO</li>
 *   <li>{@code count} — lançamentos no escopo, incluindo CANCELADO</li>
 * </ul>
 *
 * <p>Os dois mapas vêm sempre com <b>todas</b> as chaves do enum preenchidas (zeros inclusive) — quem
 * consome monta gráfico e não precisa tratar chave ausente.
 */
public record FinancialPosition(
        BigDecimal totalReceitas,
        BigDecimal totalDespesas,
        BigDecimal saldo,
        BigDecimal aReceber,
        BigDecimal vencido,
        Map<FinancialEntryStatus, BigDecimal> byStatus,
        Map<FinancialDirection, BigDecimal> byDirection,
        long count
) {
}
