package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.CPF;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

public record UpdateCustomerRequest(
    @Size(max = 255) String name,
    @Email @Size(max = 255) String email,
    @Phone String phone,
    @CPF String cpf
) {}
