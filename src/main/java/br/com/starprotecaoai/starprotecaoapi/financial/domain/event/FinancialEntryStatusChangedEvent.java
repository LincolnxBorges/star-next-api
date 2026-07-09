package br.com.starprotecaoai.starprotecaoapi.financial.domain.event;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;

import java.util.UUID;

public record FinancialEntryStatusChangedEvent(
        UUID financialEntryId,
        UUID contractId,
        FinancialEntryStatus oldStatus,
        FinancialEntryStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
