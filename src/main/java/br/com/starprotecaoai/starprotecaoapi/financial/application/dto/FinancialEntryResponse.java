package br.com.starprotecaoai.starprotecaoapi.financial.application.dto;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record FinancialEntryResponse(
        UUID id,
        FinancialEntryType type,
        FinancialDirection direction,
        FinancialEntryStatus status,
        BigDecimal amount,
        OffsetDateTime dueDate,
        OffsetDateTime paidAt,
        String description,
        String cancellationReason,
        ContractSummary contract,
        OffsetDateTime createdAt
) {
    public record ContractSummary(UUID id, String contractNumber) {}
}
