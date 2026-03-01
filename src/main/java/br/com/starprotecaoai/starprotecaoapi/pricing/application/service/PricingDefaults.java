package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.UUID;

@Component
public class PricingDefaults {

    private static final BigDecimal TAXA_ADESAO = new BigDecimal("2.0");
    private static final BigDecimal DESCONTO = new BigDecimal("20.0");

    public BigDecimal getTaxaAdesao(UUID tenantId) {
        return TAXA_ADESAO;
    }

    public BigDecimal getDesconto(UUID tenantId) {
        return DESCONTO;
    }
}
