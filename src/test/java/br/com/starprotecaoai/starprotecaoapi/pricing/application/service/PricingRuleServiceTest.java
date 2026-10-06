package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingRates;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.CreatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.UpdatePricingRuleRequest;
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
 * calculatePricing: mensalidade e adesão saem da regra, com o desconto do tenant sobre a adesão;
 * participação = FIPE × taxa, sem desconto; arredondamento em 2 casas HALF_UP.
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

    /** PUT é substituição completa: adesão nula remove a adesão que a regra tinha. */
    @Test
    void update_nullAdhesionFee_removesTheAdhesion() {
        UUID ruleId = UUID.randomUUID();
        PricingRule existing = rule("190.00", "500.00");
        when(pricingRuleRepository.findByIdAndUnitId(ruleId, unitId)).thenReturn(Optional.of(existing));
        when(pricingRuleRepository.findOverlapping(any(), any(), any(), any(), any())).thenReturn(List.of());
        when(pricingRuleRepository.save(existing)).thenReturn(existing);

        var res = service.update(unitId, ruleId, new UpdatePricingRuleRequest(
                VehicleCategory.NORMAL, BigDecimal.ZERO, new BigDecimal("50000"), new BigDecimal("210.00"), null));

        assertThat(existing.getAdhesionFee()).isNull();
        assertThat(existing.getMonthlyFee()).isEqualByComparingTo("210.00");
        assertThat(res.adhesionFee()).isNull();
    }

    @Test
    void findMatchingRule_multipleActiveMatches_returnsFirstWithout500() {
        PricingRule first = mock(PricingRule.class);
        when(pricingRuleRepository.findMatchingRules(unitId, VehicleCategory.NORMAL, new BigDecimal("40000")))
                .thenReturn(List.of(first, mock(PricingRule.class)));

        Optional<PricingRule> match = service.findMatchingRule(unitId, VehicleCategory.NORMAL, new BigDecimal("40000"));

        assertThat(match).contains(first);
    }

    private PricingRule rule(String monthlyFee, String adhesionFee) {
        return PricingRule.builder()
                .category(VehicleCategory.NORMAL)
                .rangeMin(BigDecimal.ZERO)
                .rangeMax(new BigDecimal("50000"))
                .monthlyFee(new BigDecimal(monthlyFee))
                .adhesionFee(adhesionFee == null ? null : new BigDecimal(adhesionFee))
                .build();
    }

    private void stubRates(String participationRate, String adhesionDiscount) {
        when(tenantPricingSettingsService.ratesFor(tenantId)).thenReturn(new TenantPricingRates(
                new BigDecimal(participationRate), new BigDecimal(adhesionDiscount), true));
    }

    @Test
    void calculatePricing_discountAppliesOnFixedAdhesion_participationIsFipeTimesRate() {
        stubRates("2.00", "20.00");

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "500.00"), new BigDecimal("40109.00"));

        assertThat(result.monthlyFee()).isEqualByComparingTo("190.00");
        assertThat(result.adhesionFee()).isEqualByComparingTo("500.00");
        // 500 × 0.8 — o desconto incide sobre a adesão fixa, não sobre a FIPE
        assertThat(result.adhesionFeeDiscounted()).isEqualByComparingTo("400.00");
        // 40109 × 2% = 802.18 — sem desconto
        assertThat(result.participationAmount()).isEqualByComparingTo("802.18");
    }

    @Test
    void calculatePricing_roundsHalfUp() {
        stubRates("2.00", "15.00");

        // participação: 40109.25 × 2% = 802.185 → 802.19; adesão: 333.33 × 0.85 = 283.3305 → 283.33
        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "333.33"), new BigDecimal("40109.25"));

        assertThat(result.participationAmount()).isEqualByComparingTo("802.19");
        assertThat(result.adhesionFeeDiscounted()).isEqualByComparingTo("283.33");
        assertThat(result.participationAmount().scale()).isEqualTo(2);
        assertThat(result.adhesionFeeDiscounted().scale()).isEqualTo(2);
    }

    @Test
    void calculatePricing_ruleWithoutAdhesion_hasNoDiscountedAdhesionButStillHasParticipation() {
        stubRates("2.00", "20.00");

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", null), new BigDecimal("40109.00"));

        assertThat(result.adhesionFee()).isNull();
        assertThat(result.adhesionFeeDiscounted()).isNull();
        assertThat(result.participationAmount()).isEqualByComparingTo("802.18");
    }

    @Test
    void calculatePricing_usesTheTenantRates() {
        stubRates("3.50", "10.00");

        // participação: 40109.00 × 3.5% = 1403.815 → 1403.82; adesão: 500 × 0.9 = 450.00
        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "500.00"), new BigDecimal("40109.00"));

        assertThat(result.participationAmount()).isEqualByComparingTo("1403.82");
        assertThat(result.adhesionFeeDiscounted()).isEqualByComparingTo("450.00");
        // as taxas usadas vão junto, para o snapshot na cotação (V58)
        assertThat(result.participationRate()).isEqualByComparingTo("3.50");
        assertThat(result.adhesionDiscount()).isEqualByComparingTo("10.00");
    }

    @Test
    void calculatePricing_fullDiscountZeroesTheAdhesion_notTheParticipation() {
        stubRates("2.00", "100.00");

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "500.00"), new BigDecimal("40109.00"));

        assertThat(result.adhesionFeeDiscounted()).isEqualByComparingTo("0.00");
        assertThat(result.participationAmount()).isEqualByComparingTo("802.18");
    }

    @Test
    void calculatePricing_withDefaults_adhesionHasNoDiscount() {
        when(tenantPricingSettingsService.ratesFor(tenantId)).thenReturn(new TenantPricingRates(
                PricingDefaults.PARTICIPATION_RATE, PricingDefaults.ADHESION_DISCOUNT, false));

        PricingCalculationResult result = service.calculatePricing(
                tenantId, rule("190.00", "500.00"), new BigDecimal("40109.00"));

        assertThat(result.adhesionFeeDiscounted()).isEqualByComparingTo("500.00");
        assertThat(result.participationAmount()).isEqualByComparingTo("802.18");
    }

    @Test
    void pricingDefaults_areTwoPercentParticipationAndNoAdhesionDiscount() {
        assertThat(PricingDefaults.PARTICIPATION_RATE).isEqualByComparingTo("2");
        assertThat(PricingDefaults.ADHESION_DISCOUNT).isEqualByComparingTo("0");
    }
}
