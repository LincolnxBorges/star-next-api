package br.com.starprotecaoai.starprotecaoapi.application.dto.unit;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UnitResponse(
    UUID id,
    String name,
    String address,
    String city,
    String state,
    boolean active,
    OffsetDateTime createdAt
) {}
