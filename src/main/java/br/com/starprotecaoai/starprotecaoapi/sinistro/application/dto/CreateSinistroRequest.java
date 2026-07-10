package br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.PastOrPresent;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateSinistroRequest(
    @NotNull UUID contractId,
    @NotNull SinistroType type,
    @NotBlank String description,
    @NotNull @PastOrPresent OffsetDateTime occurredAt,
    String policeReportNumber,
    @Positive BigDecimal estimatedAmount
) {}
