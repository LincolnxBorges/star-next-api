package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCustomerRequest(
    @NotBlank @Size(max = 255) String name,
    @NotBlank @Email @Size(max = 255) String email,
    @NotBlank @Size(max = 20) String phone,
    @Size(max = 14) String cpf,
    @NotBlank @Size(max = 9) String cep,
    @Size(max = 255) String street,
    @Size(max = 20) String number,
    @Size(max = 100) String complement,
    @Size(max = 100) String neighborhood,
    @Size(max = 100) String city,
    @Size(max = 2) String state
) {}
