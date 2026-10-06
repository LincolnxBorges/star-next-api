package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import java.math.BigDecimal;

/**
 * Preço de uma cotação.
 *
 * @param adhesionFee           adesão: valor fixo da regra (ou informado no preço manual); {@code null}
 *                              quando não há adesão.
 * @param adhesionFeeDiscounted adesão com o desconto do tenant — é o que se cobra na entrada;
 *                              {@code null} junto com {@code adhesionFee}.
 * @param participationAmount   participação estimada: FIPE da cotação x {@code participationRate}, sem
 *                              desconto. O associado paga no sinistro, sobre a FIPE de então.
 * @param participationRate     taxa de participação (% da FIPE) — gravada na cotação.
 * @param adhesionDiscount      desconto (%) que gerou {@code adhesionFeeDiscounted} — gravado na cotação.
 */
public record PricingCalculationResult(
        BigDecimal monthlyFee,
        BigDecimal adhesionFee,
        BigDecimal adhesionFeeDiscounted,
        BigDecimal participationAmount,
        BigDecimal participationRate,
        BigDecimal adhesionDiscount
) {}
