package br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

/**
 * Uma linha das agregações de funil de {@code QuotationRepository}: quantas cotações estão em um
 * status. Projeção tipada via {@code select new}, como {@code FinancialAggregateRow}.
 *
 * <p>Substitui o {@code List<Object[]>} que as três agregações por período devolviam. Aquela forma
 * obrigava cada caller a saber a ordem das colunas e a fazer o cast dos enums — e o cast estava escrito
 * três vezes, em {@code DashboardService} e em {@code ResumoDoFunilTool}. Interpretar linha é meio
 * caminho para recalcular o total, que é exatamente o que acontecia.
 */
public record QuotationStatusCount(QuotationStatus status, long count) {
}
