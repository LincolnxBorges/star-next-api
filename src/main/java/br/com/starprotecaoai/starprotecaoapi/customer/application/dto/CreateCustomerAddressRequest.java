package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.CEP;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.UF;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateCustomerAddressRequest(
    @NotBlank @CEP String cep,
    @Size(max = 255) String street,
    @Size(max = 20) String number,
    @Size(max = 100) String complement,
    @Size(max = 100) String neighborhood,
    @Size(max = 100) String city,
    @UF String state
) {}
