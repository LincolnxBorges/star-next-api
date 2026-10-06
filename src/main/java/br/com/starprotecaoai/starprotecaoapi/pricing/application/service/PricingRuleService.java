package br.com.starprotecaoai.starprotecaoapi.pricing.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.PricingRuleRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class PricingRuleService {

    private final PricingRuleRepository pricingRuleRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final TenantPricingSettingsService tenantPricingSettingsService;

    @Transactional(readOnly = true)
    public List<PricingRuleResponse> listActive(UUID unitId) {
        return pricingRuleRepository.findAllByUnitIdAndActiveTrue(unitId)
                .stream()
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public PricingRuleResponse create(UUID tenantId, UUID unitId, CreatePricingRuleRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant não encontrado"));
        Unit unit = unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        if (request.rangeMin().compareTo(request.rangeMax()) >= 0) {
            throw new IllegalArgumentException("Valor mínimo deve ser menor que o máximo");
        }

        validateNoOverlap(unitId, request.category(), request.rangeMin(), request.rangeMax(), null);

        PricingRule rule = PricingRule.builder()
                .tenant(tenant)
                .unit(unit)
                .category(request.category())
                .rangeMin(request.rangeMin())
                .rangeMax(request.rangeMax())
                .monthlyFee(request.monthlyFee())
                .adhesionFee(request.adhesionFee())
                .build();
        rule = pricingRuleRepository.save(rule);

        return toResponse(rule);
    }

    @Transactional
    public PricingRuleResponse update(UUID unitId, UUID ruleId, UpdatePricingRuleRequest request) {
        PricingRule rule = pricingRuleRepository.findByIdAndUnitId(ruleId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Pricing rule not found"));

        if (request.category() != null) rule.setCategory(request.category());
        if (request.rangeMin() != null) rule.setRangeMin(request.rangeMin());
        if (request.rangeMax() != null) rule.setRangeMax(request.rangeMax());
        if (request.monthlyFee() != null) rule.setMonthlyFee(request.monthlyFee());
        if (request.adhesionFee() != null) rule.setAdhesionFee(request.adhesionFee());

        if (rule.getRangeMin().compareTo(rule.getRangeMax()) >= 0) {
            throw new IllegalArgumentException("Valor mínimo deve ser menor que o máximo");
        }

        validateNoOverlap(unitId, rule.getCategory(), rule.getRangeMin(), rule.getRangeMax(), rule.getId());

        rule = pricingRuleRepository.save(rule);
        return toResponse(rule);
    }

    /** Rejeita faixa que se sobreponha a outra regra ativa da mesma unidade+categoria (evita o
     *  IncorrectResultSizeDataAccessException→500 depois, no findMatchingRule da cotação). */
    private void validateNoOverlap(UUID unitId, VehicleCategory category,
                                   BigDecimal rangeMin, BigDecimal rangeMax, UUID excludeId) {
        if (!pricingRuleRepository.findOverlapping(unitId, category, rangeMin, rangeMax, excludeId).isEmpty()) {
            throw new IllegalArgumentException(
                    "Faixa de valor sobrepõe uma regra ativa existente para esta unidade e categoria");
        }
    }

    @Transactional
    public void delete(UUID unitId, UUID ruleId) {
        PricingRule rule = pricingRuleRepository.findByIdAndUnitId(ruleId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Pricing rule not found"));
        rule.setActive(false);
        pricingRuleRepository.save(rule);
    }

    public Optional<PricingRule> findMatchingRule(UUID unitId, VehicleCategory category, BigDecimal fipeValue) {
        return pricingRuleRepository.findMatchingRules(unitId, category, fipeValue).stream().findFirst();
    }

    public PricingCalculationResult calculatePricing(UUID tenantId, PricingRule rule, BigDecimal fipeValue) {
        return calculatePricing(tenantId, rule.getMonthlyFee(), rule.getAdhesionFee(), fipeValue);
    }

    /**
     * Mensalidade e adesão informadas (regra ou entrada manual de gestor). O desconto do tenant incide
     * sobre a adesão; a participação é sempre derivada da FIPE com a taxa do tenant, sem desconto.
     *
     * @param adhesionFee {@code null} quando não há adesão — a adesão com desconto também fica {@code null}.
     */
    public PricingCalculationResult calculatePricing(UUID tenantId, BigDecimal monthlyFee,
                                                     BigDecimal adhesionFee, BigDecimal fipeValue) {
        TenantPricingRates rates = tenantPricingSettingsService.ratesFor(tenantId);
        BigDecimal taxaParticipacao = rates.participationRate();
        BigDecimal desconto = rates.adhesionDiscount();

        BigDecimal adesaoComDesconto = adhesionFee == null ? null : adhesionFee.multiply(
                BigDecimal.ONE.subtract(desconto.divide(BigDecimal.valueOf(100), 4, RoundingMode.HALF_UP))
        ).setScale(2, RoundingMode.HALF_UP);
        BigDecimal participacao = fipeValue.multiply(taxaParticipacao)
                .divide(BigDecimal.valueOf(100), 2, RoundingMode.HALF_UP);

        return new PricingCalculationResult(
                monthlyFee,
                adhesionFee,
                adesaoComDesconto,
                participacao,
                taxaParticipacao,
                desconto
        );
    }

    private PricingRuleResponse toResponse(PricingRule rule) {
        return new PricingRuleResponse(
                rule.getId(),
                rule.getCategory(),
                rule.getRangeMin(),
                rule.getRangeMax(),
                rule.getMonthlyFee(),
                rule.getAdhesionFee(),
                rule.isActive(),
                rule.getCreatedAt()
        );
    }
}
