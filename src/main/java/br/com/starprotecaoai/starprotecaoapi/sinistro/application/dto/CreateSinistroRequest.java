package br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateSinistroRequest(
    @NotNull UUID contractId,
    @NotNull SinistroType type,
    @NotBlank String description,
    @NotNull OffsetDateTime occurredAt,
    String policeReportNumber,
    BigDecimal estimatedAmount
) {}
