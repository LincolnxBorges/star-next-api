package br.com.starprotecaoai.starprotecaoapi.contract.domain.event;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;

import java.util.UUID;

public record ContractStatusChangedEvent(
        UUID contractId,
        String contractNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        ContractStatus oldStatus,
        ContractStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
