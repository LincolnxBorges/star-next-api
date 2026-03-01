package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import java.math.BigDecimal;

public record PricingCalculationResult(
        BigDecimal monthlyFee,
        BigDecimal participationQuota,
        BigDecimal adesao,
        BigDecimal adesaoComDesconto
) {}
