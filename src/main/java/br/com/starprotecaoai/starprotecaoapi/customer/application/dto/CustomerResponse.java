package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CustomerResponse(
    UUID id,
    String name,
    String email,
    String phone,
    String cpf,
    CustomerAddressResponse mainAddress,
    OffsetDateTime createdAt
) {}
