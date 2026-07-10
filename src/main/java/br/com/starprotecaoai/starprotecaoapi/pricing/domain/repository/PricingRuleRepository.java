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

    // Retorna List (ordenada) em vez de Optional: se houver faixas ativas sobrepostas (dado legado,
    // já que a sobreposição passa a ser barrada em create/update), o service pega a primeira em vez
    // de estourar IncorrectResultSizeDataAccessException → 500 na cotação.
    @Query("""
            SELECT p FROM PricingRule p
            WHERE p.unit.id = :unitId AND p.active = true
            AND p.category = :category
            AND p.rangeMin <= :fipeValue AND p.rangeMax > :fipeValue
            ORDER BY p.rangeMin
            """)
    List<PricingRule> findMatchingRules(UUID unitId, VehicleCategory category, BigDecimal fipeValue);

    // Faixas ativas da mesma unit+categoria que se intersectam com [rangeMin, rangeMax): dois
    // intervalos [a,b) e [c,d) se cruzam sse a < d e c < b. excludeId ignora a própria regra no update.
    @Query("""
            SELECT p FROM PricingRule p
            WHERE p.unit.id = :unitId AND p.active = true AND p.category = :category
            AND p.rangeMin < :rangeMax AND p.rangeMax > :rangeMin
            AND (:excludeId IS NULL OR p.id <> :excludeId)
            """)
    List<PricingRule> findOverlapping(UUID unitId, VehicleCategory category,
                                      BigDecimal rangeMin, BigDecimal rangeMax, UUID excludeId);
}
