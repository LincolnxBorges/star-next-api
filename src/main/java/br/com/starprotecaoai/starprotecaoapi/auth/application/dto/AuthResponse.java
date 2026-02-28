package br.com.starprotecaoai.starprotecaoapi.auth.application.dto;

import java.util.UUID;

public record AuthResponse(
    String accessToken,
    String refreshToken,
    UUID userId,
    UUID tenantId,
    String role
) {}
