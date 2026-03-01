package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CustomerAddressResponse(
    UUID id,
    String cep,
    String street,
    String number,
    String complement,
    String neighborhood,
    String city,
    String state,
    boolean main,
    OffsetDateTime createdAt
) {}
