package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UnitResponse(
    UUID id,
    String slug,
    String name,
    String address,
    String city,
    String state,
    boolean active,
    OffsetDateTime createdAt
) {}
