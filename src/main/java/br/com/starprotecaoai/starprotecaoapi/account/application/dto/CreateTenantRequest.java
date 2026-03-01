package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateTenantRequest(
    @NotBlank @Size(max = 255) String name,
    String logoUrl,
    @Size(max = 7) String primaryColor
) {}
