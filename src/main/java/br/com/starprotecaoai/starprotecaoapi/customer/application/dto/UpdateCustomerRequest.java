package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record UpdateCustomerRequest(
    @Size(max = 255) String name,
    @Email @Size(max = 255) String email,
    @Size(max = 20) String phone,
    @Size(max = 14) String cpf
) {}
