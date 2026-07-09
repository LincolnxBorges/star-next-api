package br.com.starprotecaoai.starprotecaoapi.financial.application.dto;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record CreateFinancialEntryRequest(
        @NotNull FinancialEntryType type,
        @NotNull FinancialDirection direction,
        @NotNull @Positive BigDecimal amount,
        @NotNull OffsetDateTime dueDate,
        UUID contractId,
        String description
) {}
