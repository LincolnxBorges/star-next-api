package br.com.starprotecaoai.starprotecaoapi.contract.application.dto;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record ContractResponse(
    UUID id,
    String contractNumber,
    ContractStatus status,
    CustomerSummary customer,
    VehicleSummary vehicle,
    PricingSummary pricing,
    SellerSummary seller,
    UUID quotationId,
    OffsetDateTime startedAt,
    OffsetDateTime suspendedAt,
    String suspensionReason,
    OffsetDateTime cancelledAt,
    String cancellationReason,
    OffsetDateTime createdAt
) {
    public record CustomerSummary(UUID id, String name, String email, String phone, String cpf) {}

    public record VehicleSummary(String plate, String brand, String model, String year,
                                  BigDecimal fipeValue, String fipeCode, VehicleCategory category) {}

    /**
     * Valores da cotação de origem ({@code Contract} não tem campos monetários). Adesão nula = sem
     * adesão; {@code participationRate} nulo em cotações anteriores à V58.
     */
    public record PricingSummary(BigDecimal monthlyFee, BigDecimal adhesionFee,
                                  BigDecimal adhesionFeeDiscounted, BigDecimal participationAmount,
                                  BigDecimal participationRate) {}

    public record SellerSummary(UUID id, String name) {}
}
