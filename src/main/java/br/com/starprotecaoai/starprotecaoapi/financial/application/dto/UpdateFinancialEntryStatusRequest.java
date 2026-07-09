package br.com.starprotecaoai.starprotecaoapi.financial.application.dto;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateFinancialEntryStatusRequest(
        @NotNull FinancialEntryStatus status,
        @Size(max = 255) String cancellationReason
) {}
