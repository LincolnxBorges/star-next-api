package br.com.starprotecaoai.starprotecaoapi.seller.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.RoundRobinConfig;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface RoundRobinConfigRepository extends JpaRepository<RoundRobinConfig, UUID> {

    Optional<RoundRobinConfig> findByUnitId(UUID unitId);

    /**
     * Cria a config da unidade se ainda não existir, de forma race-safe. Duas requisições concorrentes na
     * mesma unidade nova não colidem no {@code UNIQUE(unit_id)} — a segunda cai no {@code DO NOTHING}. As demais
     * colunas usam os defaults do banco (id, version, timestamps, method, flags).
     */
    @Modifying
    @Query(value = "INSERT INTO round_robin_configs (tenant_id, unit_id) VALUES (:tenantId, :unitId) "
            + "ON CONFLICT (unit_id) DO NOTHING", nativeQuery = true)
    void insertIfAbsent(@Param("tenantId") UUID tenantId, @Param("unitId") UUID unitId);
}
