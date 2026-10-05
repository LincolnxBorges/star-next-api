package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import java.math.BigDecimal;

/**
 * Preço de uma cotação.
 *
 * @param adhesionRate     taxa de adesão (% da FIPE) que gerou {@code adesao} — gravada na cotação.
 * @param adhesionDiscount desconto (%) que gerou {@code adesaoComDesconto} — gravado na cotação.
 */
public record PricingCalculationResult(
        BigDecimal monthlyFee,
        BigDecimal participationQuota,
        BigDecimal adesao,
        BigDecimal adesaoComDesconto,
        BigDecimal adhesionRate,
        BigDecimal adhesionDiscount
) {}
