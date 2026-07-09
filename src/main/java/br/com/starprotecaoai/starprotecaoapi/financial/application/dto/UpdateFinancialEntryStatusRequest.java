package br.com.starprotecaoai.starprotecaoapi.financial.application.dto;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateFinancialEntryStatusRequest(
        @NotNull FinancialEntryStatus status,
        String cancellationReason
) {}
