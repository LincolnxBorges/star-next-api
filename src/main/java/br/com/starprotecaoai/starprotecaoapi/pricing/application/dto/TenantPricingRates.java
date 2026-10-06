package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import java.math.BigDecimal;

/**
 * As duas taxas do tenant que o cálculo da cotação usa, em percentual, já resolvidas: a de participação
 * (sobre a FIPE) e o desconto da adesão (sobre o valor fixo da regra).
 *
 * @param customized {@code false} quando vieram dos defaults do código (tenant sem configuração).
 */
public record TenantPricingRates(BigDecimal participationRate, BigDecimal adhesionDiscount, boolean customized) {}
