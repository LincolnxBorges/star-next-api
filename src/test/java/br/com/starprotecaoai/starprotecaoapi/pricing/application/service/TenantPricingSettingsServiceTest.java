package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingRates;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.TenantPricingSettings;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.TenantPricingSettingsRepository;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/** Sem linha, valem os defaults do código; com linha, as taxas do tenant. */
@ExtendWith(MockitoExtension.class)
class TenantPricingSettingsServiceTest {

    @Mock TenantPricingSettingsRepository settingsRepository;
    @Mock TenantRepository tenantRepository;

    @InjectMocks TenantPricingSettingsService service;

    private final UUID tenantId = UUID.randomUUID();

    private static TenantPricingSettings settings(String rate, String discount) {
        return TenantPricingSettings.builder()
                .participationRate(new BigDecimal(rate))
                .adhesionDiscount(new BigDecimal(discount))
                .build();
    }

    private static TenantPricingSettingsRequest request(String rate, String discount) {
        return new TenantPricingSettingsRequest(new BigDecimal(rate), new BigDecimal(discount));
    }

    @Test
    void ratesFor_semConfiguracao_devolveOsDefaults() {
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());

        TenantPricingRates rates = service.ratesFor(tenantId);

        assertThat(rates.participationRate()).isEqualByComparingTo(PricingDefaults.PARTICIPATION_RATE);
        assertThat(rates.adhesionDiscount()).isEqualByComparingTo(PricingDefaults.ADHESION_DISCOUNT);
        assertThat(rates.customized()).isFalse();
    }

    @Test
    void ratesFor_comConfiguracao_devolveAsTaxasDoTenant() {
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.of(settings("3.50", "10.00")));

        TenantPricingRates rates = service.ratesFor(tenantId);

        assertThat(rates.participationRate()).isEqualByComparingTo("3.50");
        assertThat(rates.adhesionDiscount()).isEqualByComparingTo("10.00");
        assertThat(rates.customized()).isTrue();
    }

    @Test
    void get_semConfiguracao_marcaComoNaoCustomizado() {
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());

        var response = service.get(tenantId);

        assertThat(response.customized()).isFalse();
        assertThat(response.participationRate()).isEqualByComparingTo("2");
        assertThat(response.updatedAt()).isNull();
    }

    @Test
    void upsert_semConfiguracao_criaALinhaDoTenant() {
        Tenant tenant = new Tenant();
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        when(settingsRepository.saveAndFlush(any())).thenAnswer(i -> i.getArgument(0));

        var response = service.upsert(tenantId, request("3.00", "100.00"));

        ArgumentCaptor<TenantPricingSettings> saved = ArgumentCaptor.forClass(TenantPricingSettings.class);
        verify(settingsRepository).saveAndFlush(saved.capture());
        assertThat(saved.getValue().getTenant()).isSameAs(tenant);
        assertThat(response.participationRate()).isEqualByComparingTo("3.00");
        assertThat(response.adhesionDiscount()).isEqualByComparingTo("100.00");
        assertThat(response.customized()).isTrue();
    }

    @Test
    void upsert_comConfiguracao_alteraAMesmaLinhaSemRecarregarOTenant() {
        TenantPricingSettings existing = settings("2.00", "20.00");
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.of(existing));
        when(settingsRepository.saveAndFlush(existing)).thenReturn(existing);

        service.upsert(tenantId, request("2.50", "15.00"));

        assertThat(existing.getParticipationRate()).isEqualByComparingTo("2.50");
        assertThat(existing.getAdhesionDiscount()).isEqualByComparingTo("15.00");
        verifyNoInteractions(tenantRepository);
    }

    @Test
    void upsert_tenantInexistente_lanca404() {
        when(settingsRepository.findByTenantId(tenantId)).thenReturn(Optional.empty());
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.upsert(tenantId, request("2.00", "20.00")))
                .isInstanceOf(EntityNotFoundException.class);
        verify(settingsRepository, never()).saveAndFlush(any());
    }
}
