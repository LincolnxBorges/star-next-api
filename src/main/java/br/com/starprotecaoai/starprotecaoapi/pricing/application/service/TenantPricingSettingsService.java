package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingRates;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.TenantPricingSettings;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.TenantPricingSettingsRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

/**
 * Taxa de participação e desconto da adesão por tenant. Sem linha em {@code tenant_pricing_settings}, valem
 * as constantes de {@link PricingDefaults} — o tenant não precisa ser configurado para cotar.
 *
 * <p>Mudar a taxa <b>não reprecifica</b> nada já emitido: os valores calculados ficam gravados na
 * {@code Quotation}, e contrato, financeiro e notificações leem de lá. Só as próximas cotações mudam.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TenantPricingSettingsService {

    private final TenantPricingSettingsRepository settingsRepository;
    private final TenantRepository tenantRepository;

    /** As taxas que o cálculo da cotação usa para o tenant — painel, landing e WhatsApp Flows. */
    @Transactional(readOnly = true)
    public TenantPricingRates ratesFor(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId)
                .map(s -> new TenantPricingRates(s.getParticipationRate(), s.getAdhesionDiscount(), true))
                .orElseGet(() -> new TenantPricingRates(
                        PricingDefaults.PARTICIPATION_RATE, PricingDefaults.ADHESION_DISCOUNT, false));
    }

    @Transactional(readOnly = true)
    public TenantPricingSettingsResponse get(UUID tenantId) {
        return settingsRepository.findByTenantId(tenantId)
                .map(TenantPricingSettingsResponse::from)
                .orElseGet(TenantPricingSettingsResponse::defaults);
    }

    /**
     * Cria ou substitui a configuração. {@code PUT} e não {@code POST}: é uma linha por tenant (UNIQUE
     * da V57) com a chave no path, então a operação é idempotente. Dois administradores gravando a
     * primeira configuração ao mesmo tempo esbarram na UNIQUE → 409; edições concorrentes, no
     * {@code @Version} → 409.
     */
    @Transactional
    public TenantPricingSettingsResponse upsert(UUID tenantId, TenantPricingSettingsRequest request) {
        TenantPricingSettings settings = settingsRepository.findByTenantId(tenantId)
                .orElseGet(() -> TenantPricingSettings.builder().tenant(loadTenant(tenantId)).build());

        settings.setParticipationRate(request.participationRate());
        settings.setAdhesionDiscount(request.adhesionDiscount());

        TenantPricingSettings saved = settingsRepository.saveAndFlush(settings);
        log.info("Tenant {}: taxa de participação {}% e desconto da adesão {}% configurados",
                tenantId, saved.getParticipationRate(), saved.getAdhesionDiscount());
        return TenantPricingSettingsResponse.from(saved);
    }

    private Tenant loadTenant(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
    }
}
