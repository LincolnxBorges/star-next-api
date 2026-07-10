package br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;

/**
 * Dados para criar um veículo, como parâmetro único de {@code VehicleService.create} — evita a sequência
 * de Strings adjacentes posicionais (fuel/color/brand/model), onde uma transposição compilaria sem erro.
 */
public record CreateVehicleData(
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
