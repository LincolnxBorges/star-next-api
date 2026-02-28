package br.com.starprotecaoai.starprotecaoapi.tenant.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor
) {}
