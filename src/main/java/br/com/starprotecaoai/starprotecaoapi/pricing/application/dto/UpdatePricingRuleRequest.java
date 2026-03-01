package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;

public record UpdatePricingRuleRequest(
        VehicleCategory category,
        BigDecimal rangeMin,
        BigDecimal rangeMax,
        BigDecimal monthlyFee,
        BigDecimal participationQuota
) {}
