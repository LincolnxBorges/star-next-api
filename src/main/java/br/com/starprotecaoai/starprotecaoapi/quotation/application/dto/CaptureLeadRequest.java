package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;

/**
 * Comando interno de captura de lead, montado pelo funil público quando o lookup da placa falha com
 * {@code saveAsLead = true}. <b>Não é payload de API</b> — não há endpoint que o receba, porque lead
 * não é criado à mão: ele nasce do funil.
 *
 * <p>{@code vehicle} vem {@code null} em {@code NOT_FOUND} e {@code API_ERROR} (o lookup nem chegou a
 * resolver o veículo) e preenchido em {@code OVER_LIMIT} e {@code FIPE_NOT_FOUND}.
 */
public record CaptureLeadRequest(
        String customerName,
        String customerEmail,
        String customerPhone,
        String cep,
        String street,
        String number,
        String complement,
        String neighborhood,
        String city,
        String state,
        String plate,
        VehicleLookupError lookupError,
        VehicleResponse vehicle,
        TrafficOrigin origin
) {}
