package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import java.math.BigDecimal;

/**
 * Taxas de quem não tem linha em {@code tenant_pricing_settings} (V57). Mudar estes valores muda o
 * preço de todo tenant não customizado.
 */
public final class PricingDefaults {

    /** Percentual da FIPE que o associado paga como participação no sinistro. */
    public static final BigDecimal PARTICIPATION_RATE = new BigDecimal("2.00");

    /**
     * Percentual de desconto sobre a adesão fixa. Zero: até a V59 o default de 20% incidia sobre o % da
     * FIPE (adesão e participação estavam trocadas); mantê-lo faria toda operadora não configurada passar
     * a dar desconto na adesão fixa sem ter pedido (decisão D2 do plano de 2026-10-05).
     */
    public static final BigDecimal ADHESION_DISCOUNT = new BigDecimal("0.00");

    private PricingDefaults() {
    }
}
