package br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;

public record VehicleResponse(
        String plate,
        String brand,
        String model,
        String year,
        BigDecimal fipeValue,
        String fipeCode,
        String fuel,
        String color,
        VehicleCategory category,
        UsageType usageType
) {}
