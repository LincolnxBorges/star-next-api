package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;

/**
 * Índice de sinistralidade da unidade: sinistros pagos no período sobre a receita mensal contratada. O KPI
 * existencial do modelo mutualista — passou do teto, o rateio quebra. Números vêm do JSON (render determinístico).
 *
 * <p>v1: denominador = receita CONTRATADA (soma das mensalidades dos contratos ATIVOS), não caixa realizado —
 * a recorrência de mensalidade ainda não é gerada. Para {@code period=mes} é a sinistralidade mensal padrão.
 *
 * @param period            rótulo do período do numerador (hoje/semana/mes)
 * @param sinistrosPagos    total pago em sinistros no período (numerador)
 * @param receitaContratada receita mensal contratada (denominador)
 * @param indicePercentual  sinistrosPagos / receitaContratada * 100 (0 se não há receita contratada)
 */
public record IndiceSinistralidadeResult(
        String period,
        BigDecimal sinistrosPagos,
        BigDecimal receitaContratada,
        BigDecimal indicePercentual
) {
}
