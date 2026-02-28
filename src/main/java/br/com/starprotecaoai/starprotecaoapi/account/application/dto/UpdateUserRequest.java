package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateUserRequest(
    @Size(max = 255) String fullName,
    @Size(max = 20) String phone,
    Boolean active
) {}
