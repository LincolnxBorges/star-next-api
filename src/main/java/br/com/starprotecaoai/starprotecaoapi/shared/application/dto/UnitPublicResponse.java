package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import java.util.UUID;

/** Resposta pública (sem auth) da unidade por slug — só branding, sem PII do tenant. */
public record UnitPublicResponse(
        UUID id, String slug, String name,
        UUID tenantId, String tenantName, String tenantLogoUrl, String tenantPrimaryColor
) {}
