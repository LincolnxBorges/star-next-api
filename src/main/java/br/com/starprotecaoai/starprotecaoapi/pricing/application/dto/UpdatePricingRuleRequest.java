package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

// Update parcial (campos null são ignorados no service); quando presentes, valores monetários não podem ser negativos.
public record UpdatePricingRuleRequest(
        VehicleCategory category,
        @PositiveOrZero BigDecimal rangeMin,
        @PositiveOrZero BigDecimal rangeMax,
        @PositiveOrZero BigDecimal monthlyFee,
        @PositiveOrZero BigDecimal participationQuota
) {}
