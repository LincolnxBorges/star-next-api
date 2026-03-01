package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record PricingRuleResponse(
        UUID id,
        VehicleCategory category,
        BigDecimal rangeMin,
        BigDecimal rangeMax,
        BigDecimal monthlyFee,
        BigDecimal participationQuota,
        boolean active,
        OffsetDateTime createdAt
) {}
