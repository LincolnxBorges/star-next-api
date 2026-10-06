package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.TenantPricingSettingsService;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.TenantPricingSettings;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.TenantPricingSettingsRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Contra o Postgres de verdade: a V57 (UNIQUE e CHECKs), o upsert reaproveitando a mesma linha, o
 * isolamento entre tenants e o cálculo da cotação lendo a taxa do banco.
 *
 * <p>Não é {@code @Transactional}, como o {@code TenantWhatsAppTemplateIntegrationTest}: cada chamada
 * do service roda na transação dele, como em produção.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TenantPricingSettingsIntegrationTest {

    private static final UUID SEEDED_OWNER_ID = UUID.fromString("a0000000-0000-0000-0000-000000000001");

    @Autowired private TenantPricingSettingsService service;
    @Autowired private PricingRuleService pricingRuleService;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private TenantPricingSettingsRepository settingsRepository;

    private UUID tenantId;

    @BeforeEach
    void setUp() {
        tenantId = novoTenant().getId();
    }

    private Tenant novoTenant() {
        return tenantRepository.save(Tenant.builder()
                .slug("preco-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Pricing Test Tenant")
                .ownerId(SEEDED_OWNER_ID)
                .active(true)
                .build());
    }

    private static TenantPricingSettingsRequest req(String rate, String discount) {
        return new TenantPricingSettingsRequest(new BigDecimal(rate), new BigDecimal(discount));
    }

    private static PricingRule regra() {
        return PricingRule.builder()
                .category(VehicleCategory.NORMAL)
                .rangeMin(BigDecimal.ZERO)
                .rangeMax(new BigDecimal("50000"))
                .monthlyFee(new BigDecimal("190.00"))
                .adhesionFee(new BigDecimal("500.00"))
                .build();
    }

    @Test
    void semConfiguracaoOCalculoUsaOsDefaults() {
        assertThat(service.get(tenantId).customized()).isFalse();

        var pricing = pricingRuleService.calculatePricing(tenantId, regra(), new BigDecimal("40109.00"));

        assertThat(pricing.participationAmount()).isEqualByComparingTo("802.18");
        // default sem desconto: a adesão fixa sai cheia
        assertThat(pricing.adhesionFeeDiscounted()).isEqualByComparingTo("500.00");
    }

    @Test
    void upsertCriaEDepoisAlteraAMesmaLinha_eOCalculoPassaAUsarATaxaDoTenant() {
        var criado = service.upsert(tenantId, req("3.00", "10.00"));
        assertThat(criado.customized()).isTrue();
        assertThat(criado.updatedAt()).isNotNull();
        UUID linha = settingsRepository.findByTenantId(tenantId).orElseThrow().getId();

        service.upsert(tenantId, req("3.50", "100.00"));

        assertThat(settingsRepository.findByTenantId(tenantId).orElseThrow().getId()).isEqualTo(linha);
        var pricing = pricingRuleService.calculatePricing(tenantId, regra(), new BigDecimal("40109.00"));
        assertThat(pricing.participationAmount()).isEqualByComparingTo("1403.82");
        assertThat(pricing.adhesionFeeDiscounted()).isEqualByComparingTo("0.00");
    }

    @Test
    void aConfiguracaoDeUmTenantNaoAlcancaOOutro() {
        UUID outro = novoTenant().getId();

        service.upsert(tenantId, req("5.00", "0.00"));

        assertThat(service.get(outro).customized()).isFalse();
        assertThat(service.ratesFor(outro).participationRate()).isEqualByComparingTo("2");
        assertThat(settingsRepository.findByTenantId(outro)).isEmpty();
    }

    /** A UNIQUE da V57 é o backstop da corrida entre dois administradores na primeira gravação. */
    @Test
    void aUniquePorTenantValeNoBanco() {
        service.upsert(tenantId, req("3.00", "10.00"));

        var duplicata = TenantPricingSettings.builder()
                .tenant(tenantRepository.findById(tenantId).orElseThrow())
                .participationRate(new BigDecimal("4.00"))
                .adhesionDiscount(new BigDecimal("0.00"))
                .build();

        assertThatThrownBy(() -> settingsRepository.saveAndFlush(duplicata))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Os CHECKs da V57 seguram percentual fora de [0, 100] mesmo sem passar pelo DTO. */
    @Test
    void osChecksDePercentualValemNoBanco() {
        var foraDaFaixa = TenantPricingSettings.builder()
                .tenant(tenantRepository.findById(tenantId).orElseThrow())
                .participationRate(new BigDecimal("2.00"))
                .adhesionDiscount(new BigDecimal("100.01"))
                .build();

        assertThatThrownBy(() -> settingsRepository.saveAndFlush(foraDaFaixa))
                .isInstanceOf(DataIntegrityViolationException.class);
    }
}
