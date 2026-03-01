package br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record BlacklistEntryResponse(
        UUID id,
        String brand,
        String model,
        String reason,
        boolean active,
        OffsetDateTime createdAt
) {}
