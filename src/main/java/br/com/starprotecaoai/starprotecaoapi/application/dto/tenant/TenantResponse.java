package br.com.starprotecaoai.starprotecaoapi.application.dto.tenant;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TenantResponse(
    UUID id,
    String slug,
    String name,
    String logoUrl,
    String primaryColor,
    UUID ownerId,
    boolean active,
    OffsetDateTime createdAt
) {}
