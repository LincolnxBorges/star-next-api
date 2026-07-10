package br.com.starprotecaoai.starprotecaoapi.seller.domain.event;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;

import java.util.UUID;

/** Publicado quando o status de um vendedor muda — consumido pelo AuditLogListener (auditoria síncrona). */
public record SellerStatusChangedEvent(
        UUID sellerId,
        SellerStatus oldStatus,
        SellerStatus newStatus,
        UUID tenantId
) {}
