package br.com.starprotecaoai.starprotecaoapi.pricing.application.dto;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingDefaults;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.TenantPricingSettings;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * A taxa de participação e o desconto da adesão em vigor para o tenant. Não carrega nada do {@code Tenant} (associação LAZY,
 * {@code open-in-view=false}).
 *
 * @param customized {@code false} quando o tenant não tem configuração e valem os defaults do código —
 *                   o front usa para mostrar "padrão".
 * @param updatedAt  {@code null} quando {@code customized = false}.
 */
public record TenantPricingSettingsResponse(
        BigDecimal participationRate,
        BigDecimal adhesionDiscount,
        boolean customized,
        OffsetDateTime updatedAt
) {

    public static TenantPricingSettingsResponse from(TenantPricingSettings settings) {
        return new TenantPricingSettingsResponse(
                settings.getParticipationRate(), settings.getAdhesionDiscount(), true, settings.getUpdatedAt());
    }

    public static TenantPricingSettingsResponse defaults() {
        return new TenantPricingSettingsResponse(
                PricingDefaults.PARTICIPATION_RATE, PricingDefaults.ADHESION_DISCOUNT, false, null);
    }
}
