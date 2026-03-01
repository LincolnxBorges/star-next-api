package br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record SinistroResponse(
    UUID id,
    String claimNumber,
    SinistroType type,
    SinistroStatus status,
    ContractSummary contract,
    CustomerSummary customer,
    VehicleSummary vehicle,
    String description,
    OffsetDateTime occurredAt,
    String policeReportNumber,
    BigDecimal estimatedAmount,
    BigDecimal approvedAmount,
    String denialReason,
    OffsetDateTime paidAt,
    List<DocumentSummary> documents,
    OffsetDateTime createdAt
) {
    public record ContractSummary(UUID id, String contractNumber) {}
    public record CustomerSummary(UUID id, String name, String cpf) {}
    public record VehicleSummary(String plate, String brand, String model, String year) {}
    public record DocumentSummary(UUID id, String originalFilename, String contentType,
                                   long fileSize, String description, OffsetDateTime createdAt) {}
}
