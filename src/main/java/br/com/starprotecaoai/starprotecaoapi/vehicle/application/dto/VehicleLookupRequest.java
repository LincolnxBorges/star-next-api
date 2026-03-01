package br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.Placa;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

public record VehicleLookupRequest(
        @NotBlank @Placa String plate,
        @NotNull ClientCategory clientCategory,
        @NotNull UsageType usageType
) {}
