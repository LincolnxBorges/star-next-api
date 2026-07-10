package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

/**
 * Payload público de cotação. Só carrega o que o lead legitimamente informa: dados de contato,
 * endereço, placa e uso. O veículo (FIPE/marca/modelo/categoria) e todo o pricing são recomputados
 * no servidor via {@code VehicleLookupService} — valores monetários enviados pelo cliente são ignorados.
 * {@code clientCategory} é uma dica opcional para a categorização (o servidor cai em fallback se ausente).
 */
public record PublicQuotationRequest(
        @NotBlank String customerName,
        String customerEmail,
        @NotBlank String customerPhone,
        @NotBlank String cep,
        @NotBlank String street,
        @NotBlank String number,
        String complement,
        @NotBlank String neighborhood,
        @NotBlank String city,
        @NotBlank String state,
        @NotBlank String plate,
        @NotNull UsageType usageType,
        ClientCategory clientCategory
) {}
