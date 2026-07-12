package br.com.starprotecaoai.starprotecaoapi.ai.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.entity.AiToolInvocation;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AiToolInvocationRepository extends JpaRepository<AiToolInvocation, UUID> {

    long countByTenantId(UUID tenantId);

    long countByTenantIdAndToolName(UUID tenantId, String toolName);

    // Quota por tenant: nº de invocações na janela deslizante (createdAt > since). Reusa a audit table.
    long countByTenantIdAndCreatedAtAfter(UUID tenantId, OffsetDateTime since);
}
