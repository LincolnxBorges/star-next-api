package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;

import java.util.UUID;

public record SinistroStatusChangedEvent(
        UUID sinistroId,
        String claimNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        SinistroStatus oldStatus,
        SinistroStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
