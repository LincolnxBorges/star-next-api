package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.CPF;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Placa;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.util.UUID;

public record CreateQuotationRequest(
    // Customer data
    @NotBlank String customerName,
    @NotBlank @Email String customerEmail,
    @NotBlank @Phone String customerPhone,
    @CPF String customerCpf,
    @NotNull @Valid CreateCustomerAddressRequest customerAddress,

    // Vehicle data (from lookup)
    @NotBlank @Placa String plate,
    @NotBlank String brand,
    @NotBlank String model,
    @NotBlank String year,
    @NotNull BigDecimal fipeValue,
    @NotBlank String fipeCode,
    String fuel,
    String color,
    @NotNull VehicleCategory category,
    @NotNull UsageType usageType,

    // Pricing data (from lookup)
    @NotNull BigDecimal monthlyFee,
    BigDecimal participationQuota,
    @NotNull BigDecimal adesao,
    @NotNull BigDecimal adesaoComDesconto,

    // Optional
    UUID sellerId,
    String notes
) {}
