package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record QuotationResponse(
    UUID id,
    QuotationStatus status,
    CustomerSummary customer,
    VehicleSummary vehicle,
    PricingSummary pricing,
    SellerSummary seller,
    String notes,
    String rejectionReason,
    OffsetDateTime expiresAt,
    OffsetDateTime createdAt
) {
    public record CustomerSummary(UUID id, String name, String email, String phone) {}

    public record VehicleSummary(String plate, String brand, String model, String year,
                                  BigDecimal fipeValue, String fipeCode, VehicleCategory category) {}

    public record PricingSummary(BigDecimal monthlyFee, BigDecimal participationQuota,
                                  BigDecimal adesao, BigDecimal adesaoComDesconto) {}

    public record SellerSummary(UUID id, String name) {}
}
