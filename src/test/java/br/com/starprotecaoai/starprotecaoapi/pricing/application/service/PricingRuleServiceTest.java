package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.AdhesionRates;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.CreatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.PricingRuleRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Faixas de pricing: sobreposição é rejeitada com 400 no create/update, e findMatchingRule é resiliente
 * a faixas ativas ambíguas (dado legado) — pega a primeira em vez de estourar 500 na cotação.
 * calculatePricing: mensalidade e participação saem da regra; adesão = FIPE × taxa, com desconto por
 * cima, ambas arredondadas em 2 casas HALF_UP.
 */
@ExtendWith(MockitoExtension.class)
class PricingRuleServiceTest {

    @Mock PricingRuleRepository pricingRuleRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;
    @Mock TenantPricingSettingsService tenantPricingSettingsService;

    @InjectMocks PricingRuleService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    private CreatePricingRuleRequest request(String min, String max) {
        return new CreatePricingRuleRequest(
                VehicleCategory.NORMAL, new BigDecimal(min), new BigDecimal(max),
                new BigDecimal("189.90"), new BigDecimal("5000"));
    }

    private void stubTenantAndUnit() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
    }

    @Test
    void create_overlappingRange_isRejected() {
        stubTenantAndUnit();
        when(pricingRuleRepository.findOverlapping(eq(unitId), eq(VehicleCategory.NORMAL), any(), any(), isNull()))
                .thenReturn(List.of(mock(PricingRule.class)));

        assertThatThrownBy(() -> service.create(tenantId, unitId, request("30000", "80000")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("sobrep");

        verify(pricingRuleRepository, never()).save(any());
    }

    @Test
    void create_noOverlap_saves() {
        stubTenantAndUnit();
        when(pricingRuleRepository.findOverlapping(eq(unitId), eq(VehicleCategory.NORMAL), any(), any(), isNull()))
                .thenReturn(List.of());
        when(pricingRuleRepository.save(any(PricingRule.class))).thenAnswer(i -> i.getArgument(0));

        var res = service.create(tenantId, unitId, request("0", "50000"));

        assertThat(res.category()).isEqualTo(VehicleCategory.NORMAL);
        verify(pricingRuleRepository).save(any(PricingRule.class));
    }

    @Test
    void findMatchingRule_multipleActiveMatches_returnsFirstWithout500() {
        PricingRule first = mock(PricingRule.class);
        when(pricingRuleRepository.findMatchingRules(unitId, VehicleCategory.NORMAL, new BigDecimal("40000")))
                .thenReturn(List.of(first, mock(PricingRule.class)));

        Optional<PricingRule> match = service.findMatchingRule(unitId, VehicleCategory.NORMAL, new BigDecimal("40000"));

        assertThat(match).contains(first);
    }

    private PricingRule rule(String monthlyFee, String participationQuota) {
        return PricingRule.builder()
                .category(VehicleCategory.NORMAL)
                .rangeMin(BigDecimal.ZERO)
                .rangeMax(new BigDecimal("50000"))
                .monthlyFee(new BigDecimal(monthlyFee))
                .participationQuota(participationQuota == null ? null : new BigDecimal(participationQuota))
                .build();
    }

    private void stubDefaultRates() {
        when(tenantPricingSettingsService.ratesFor(tenantId)).thenReturn(new AdhesionRates(
                PricingDefaults.ADHESION_RATE, PricingDefaults.ADHESION_DISCOUNT, false));
    }

    @Test
    void calculatePricing_adesaoIsFipeTimesRate_andDiscountAppliesOnTop() {
        stubDefaultRates();

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "10.00"), new BigDecimal("40109.00"));

        assertThat(result.monthlyFee()).isEqualByComparingTo("190.00");
        assertThat(result.participationQuota()).isEqualByComparingTo("10.00");
        assertThat(result.adesao()).isEqualByComparingTo("802.18");
        assertThat(result.adesaoComDesconto()).isEqualByComparingTo("641.74");
    }

    @Test
    void calculatePricing_roundsAdesaoHalfUp() {
        stubDefaultRates();

        // 40109.25 × 2% = 802.185 → 802.19; × 0.8 = 641.752 → 641.75
        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "10.00"), new BigDecimal("40109.25"));

        assertThat(result.adesao()).isEqualByComparingTo("802.19");
        assertThat(result.adesaoComDesconto()).isEqualByComparingTo("641.75");
        assertThat(result.adesao().scale()).isEqualTo(2);
        assertThat(result.adesaoComDesconto().scale()).isEqualTo(2);
    }

    @Test
    void calculatePricing_nullParticipationQuotaPropagatesNull() {
        stubDefaultRates();

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", null), new BigDecimal("40109.00"));

        assertThat(result.participationQuota()).isNull();
    }

    @Test
    void calculatePricing_usesTheTenantRates() {
        when(tenantPricingSettingsService.ratesFor(tenantId)).thenReturn(new AdhesionRates(
                new BigDecimal("3.50"), new BigDecimal("10.00"), true));

        // 40109.00 × 3.5% = 1403.815 → 1403.82; × 0.9 = 1263.438 → 1263.44
        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "10.00"), new BigDecimal("40109.00"));

        assertThat(result.adesao()).isEqualByComparingTo("1403.82");
        assertThat(result.adesaoComDesconto()).isEqualByComparingTo("1263.44");
        // as taxas usadas vão junto, para o snapshot na cotação (V58)
        assertThat(result.adhesionRate()).isEqualByComparingTo("3.50");
        assertThat(result.adhesionDiscount()).isEqualByComparingTo("10.00");
    }

    @Test
    void calculatePricing_fullDiscountZeroesAdesaoComDesconto() {
        when(tenantPricingSettingsService.ratesFor(tenantId)).thenReturn(new AdhesionRates(
                new BigDecimal("2.00"), new BigDecimal("100.00"), true));

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "10.00"), new BigDecimal("40109.00"));

        assertThat(result.adesao()).isEqualByComparingTo("802.18");
        assertThat(result.adesaoComDesconto()).isEqualByComparingTo("0.00");
    }

    @Test
    void pricingDefaults_areTwoPercentAdesaoAndTwentyPercentDiscount() {
        assertThat(PricingDefaults.ADHESION_RATE).isEqualByComparingTo("2");
        assertThat(PricingDefaults.ADHESION_DISCOUNT).isEqualByComparingTo("20");
    }
}
