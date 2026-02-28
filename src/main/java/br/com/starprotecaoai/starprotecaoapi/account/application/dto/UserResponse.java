package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record UserResponse(
    UUID id,
    String email,
    String fullName,
    String phone,
    String role,
    boolean active,
    OffsetDateTime createdAt
) {}
