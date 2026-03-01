package br.com.starprotecaoai.starprotecaoapi.audit.application.dto;

import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        AuditEntityType entityType,
        UUID entityId,
        String entityNumber,
        String action,
        String oldValue,
        String newValue,
        UUID userId,
        String userName,
        OffsetDateTime createdAt
) {}
