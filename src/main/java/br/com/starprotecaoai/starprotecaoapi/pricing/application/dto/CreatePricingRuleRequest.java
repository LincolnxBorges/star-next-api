package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

// participationQuota é opcional (regra sem participação), mas quando vem não pode ser negativa — mesma
// regra do UpdatePricingRuleRequest e do chk_pricing_participation_non_negative (V56).
public record CreatePricingRuleRequest(
        @NotNull VehicleCategory category,
        @NotNull @PositiveOrZero BigDecimal rangeMin,
        @NotNull @PositiveOrZero BigDecimal rangeMax,
        @NotNull @PositiveOrZero BigDecimal monthlyFee,
        @PositiveOrZero BigDecimal participationQuota
) {}
