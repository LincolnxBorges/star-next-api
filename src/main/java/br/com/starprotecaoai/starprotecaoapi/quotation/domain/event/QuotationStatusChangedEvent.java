package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

import java.util.UUID;

public record QuotationStatusChangedEvent(
        UUID quotationId,
        // Cotação não tem número sequencial; a placa é o identificador humano usado na auditoria.
        String vehiclePlate,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        QuotationStatus oldStatus,
        QuotationStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
