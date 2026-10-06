package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import java.math.BigDecimal;

/**
 * As duas taxas que o cálculo da adesão usa, em percentual, já resolvidas para um tenant.
 *
 * @param customized {@code false} quando vieram dos defaults do código (tenant sem configuração).
 */
public record AdhesionRates(BigDecimal adhesionRate, BigDecimal adhesionDiscount, boolean customized) {}
