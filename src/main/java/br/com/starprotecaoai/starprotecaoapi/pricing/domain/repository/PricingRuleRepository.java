package br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.math.BigDecimal;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;

public interface PricingRuleRepository extends JpaRepository<PricingRule, UUID> {

    List<PricingRule> findAllByUnitIdAndActiveTrue(UUID unitId);

    /**
     * Unidade sem NENHUMA regra ativa cai em {@code FIPE_NOT_FOUND} em <b>100%</b> das visitas da
     * landing: a página parece funcionar, o cliente paga o anúncio e nunca sai uma cotação — falha
     * silenciosa para a plataforma, visível para o cliente. O painel precisa saber disso.
     */
    boolean existsByUnitIdAndActiveTrue(UUID unitId);

    /**
     * Mesma pergunta, para uma listagem inteira. Uma query por tenant em vez de uma por unidade —
     * {@code existsBy...} dentro do {@code map} da página seria N+1 na tela mais aberta do painel.
     */
    @Query("SELECT DISTINCT p.unit.id FROM PricingRule p "
            + "WHERE p.unit.tenant.id = :tenantId AND p.active = true")
    Set<UUID> findUnitIdsWithActiveRules(UUID tenantId);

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
