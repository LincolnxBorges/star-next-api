package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import java.math.BigDecimal;

/**
 * Taxas de adesão de quem não tem linha em {@code tenant_pricing_settings} (V57). Eram as únicas
 * taxas até a precificação por tenant; mudar estes valores muda o preço de todo tenant não customizado.
 */
public final class PricingDefaults {

    /** Percentual da FIPE cobrado como adesão. */
    public static final BigDecimal ADHESION_RATE = new BigDecimal("2.00");

    /** Percentual de desconto sobre a adesão. */
    public static final BigDecimal ADHESION_DISCOUNT = new BigDecimal("20.00");

    private PricingDefaults() {
    }
}
