package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import br.com.starprotecaoai.starprotecaoapi.membership.domain.enums.TenantRole;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record CreateUserRequest(
    @NotBlank @Email String email,
    @NotBlank @Size(min = 8, max = 100) String password,
    @NotBlank @Size(max = 255) String fullName,
    @Size(max = 20) String phone,
    @NotNull TenantRole role
) {}
