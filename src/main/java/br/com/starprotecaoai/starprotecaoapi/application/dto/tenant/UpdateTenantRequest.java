package br.com.starprotecaoai.starprotecaoapi.application.dto.tenant;

import jakarta.validation.constraints.Size;

public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor
) {}
