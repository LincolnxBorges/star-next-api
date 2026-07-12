package br.com.starprotecaoai.starprotecaoapi.ai.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.entity.AiToolInvocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface AiToolInvocationRepository extends JpaRepository<AiToolInvocation, UUID> {

    long countByTenantId(UUID tenantId);

    long countByTenantIdAndToolName(UUID tenantId, String toolName);
}
