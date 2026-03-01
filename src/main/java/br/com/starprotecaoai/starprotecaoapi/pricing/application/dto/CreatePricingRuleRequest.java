package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

public record CreatePricingRuleRequest(
        @NotNull VehicleCategory category,
        @NotNull @PositiveOrZero BigDecimal rangeMin,
        @NotNull BigDecimal rangeMax,
        @NotNull @PositiveOrZero BigDecimal monthlyFee,
        BigDecimal participationQuota
) {}
