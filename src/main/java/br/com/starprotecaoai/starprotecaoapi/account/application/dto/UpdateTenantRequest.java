package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateTenantRequest(
    @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor,
    String customDomain,
    Boolean active
) {}
