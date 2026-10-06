package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PositiveOrZero;

import java.math.BigDecimal;

/**
 * Substituição completa da regra ({@code PUT}): os campos obrigatórios são os mesmos do create, e
 * {@code adhesionFee} nulo <b>remove</b> a adesão. Era um update parcial que ignorava nulos — e com isso
 * não havia como tirar a adesão de uma regra (a adesão pode não existir; CONTEXT.md, seção Preço).
 */
public record UpdatePricingRuleRequest(
        @NotNull VehicleCategory category,
        @NotNull @PositiveOrZero BigDecimal rangeMin,
        @NotNull @PositiveOrZero BigDecimal rangeMax,
        @NotNull @PositiveOrZero BigDecimal monthlyFee,
        @PositiveOrZero BigDecimal adhesionFee
) {}
