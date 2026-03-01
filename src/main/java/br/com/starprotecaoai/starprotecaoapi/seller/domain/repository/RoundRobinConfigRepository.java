package br.com.starprotecaoai.starprotecaoapi.seller.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.RoundRobinConfig;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface RoundRobinConfigRepository extends JpaRepository<RoundRobinConfig, UUID> {

    Optional<RoundRobinConfig> findByTenantId(UUID tenantId);
}
