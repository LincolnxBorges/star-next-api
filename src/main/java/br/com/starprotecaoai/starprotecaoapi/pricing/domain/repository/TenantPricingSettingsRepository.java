package br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.TenantPricingSettings;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface TenantPricingSettingsRepository extends JpaRepository<TenantPricingSettings, UUID> {

    /**
     * A chave é o tenant, não o {@code id}: é a chave natural (UNIQUE da V57), e buscar por {@code id}
     * solto seria IDOR cross-tenant — o {@code validateTenantWideAccess} valida o tenant do path, não a
     * dona da linha.
     */
    Optional<TenantPricingSettings> findByTenantId(UUID tenantId);
}
