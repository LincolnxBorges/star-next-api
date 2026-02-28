package br.com.starprotecaoai.starprotecaoapi.application.dto.user;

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
