package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Mudança de status de um sinistro.
 *
 * <p>Carrega os IDs para a auditoria (síncrona) e os dados materializados para a notificação
 * (assíncrona, fora de transação com {@code open-in-view=false}, onde LAZY estoura).
 *
 * <p>Tipo, data do evento e veículo entraram porque o e-mail ao associado repete os dados do sinistro
 * — num momento em que ele está tenso, receber "seu sinistro mudou de status" sem dizer <b>qual</b>
 * sinistro é pior que não receber nada.
 *
 * @param approvedAmount valor aprovado. Nulável: só existe a partir de {@code APROVADO}.
 * @param denialReason   motivo da negativa. Diferente do {@code rejectionReason} da cotação, este
 *                       <b>é</b> voltado ao associado — a regra do sinistro exige informá-lo.
 */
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
        UUID unitId,
        SinistroType type,
        OffsetDateTime occurredAt,
        String vehicleDescription,
        String vehiclePlate,
        BigDecimal estimatedAmount,
        BigDecimal approvedAmount,
        String denialReason
) {}
