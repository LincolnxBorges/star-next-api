package br.com.starprotecaoai.starprotecaoapi.application.dto.auth;

import java.util.UUID;

public record AuthResponse(
    String accessToken,
    String refreshToken,
    UUID userId,
    UUID tenantId,
    String role
) {}
