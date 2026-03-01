package br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface PricingRuleRepository extends JpaRepository<PricingRule, UUID> {

    List<PricingRule> findAllByUnitIdAndActiveTrue(UUID unitId);

    Optional<PricingRule> findByIdAndUnitId(UUID id, UUID unitId);

    @Query("""
            SELECT p FROM PricingRule p
            WHERE p.unit.id = :unitId AND p.active = true
            AND p.category = :category
            AND p.rangeMin <= :fipeValue AND p.rangeMax > :fipeValue
            """)
    Optional<PricingRule> findMatchingRule(UUID unitId, VehicleCategory category, BigDecimal fipeValue);
}
