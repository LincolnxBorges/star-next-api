package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.util.Map;

/**
 * Payload escopado devolvido por {@code resumo_do_funil}. Mesma forma do {@code QuotationStats} do
 * dashboard (byStatus em ordem de enum, zeros preenchidos), mais o rótulo do período. O front renderiza
 * estes números de forma determinística — o modelo só narra por cima (número na tela vem do JSON).
 *
 * @param period         rótulo do período consultado (hoje/semana/mes)
 * @param total          total de cotações no período
 * @param byStatus       contagem por status ({@code QuotationStatus.name()} → count)
 * @param conversionRate % de CONVERTED sobre o total, 2 casas
 */
public record FunnelResult(
        String period,
        long total,
        Map<String, Long> byStatus,
        double conversionRate
) {
}
