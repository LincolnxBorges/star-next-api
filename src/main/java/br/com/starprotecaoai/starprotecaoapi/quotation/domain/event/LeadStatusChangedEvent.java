package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;

import java.util.UUID;

/**
 * Publicado por {@code LeadService.updateStatus}, no padrão de {@link QuotationStatusChangedEvent}.
 *
 * <p>Nenhum listener consome este evento ainda. Ele existe porque é assim que efeito colateral entra
 * neste projeto: auditoria em {@code audit_logs} (valor novo em {@code AuditEntityType} + listener
 * síncrono) e notificação ao vendedor entram por listener, sem acoplar nada ao service.
 */
public record LeadStatusChangedEvent(
        UUID leadId,
        // Lead não tem número sequencial; a placa é o identificador humano, como em QuotationStatusChangedEvent.
        String vehiclePlate,
        String customerName,
        String customerEmail,
        String customerPhone,
        LeadStatus oldStatus,
        LeadStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
