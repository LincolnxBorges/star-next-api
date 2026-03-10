package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record TenantResponse(
    UUID id,
    String slug,
    String name,
    String logoUrl,
    String primaryColor,
    String customDomain,
    UUID ownerId,
    boolean active,
    OffsetDateTime createdAt
) {}
