package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CustomerResponse(
    UUID id,
    String name,
    String email,
    String phone,
    String cpf,
    CustomerAddressResponse mainAddress,

    /**
     * Preferências de notificação (V55).
     *
     * @param whatsappOptInAt quando o consentimento de WhatsApp foi registrado. Vai na resposta para o
     *                        painel poder mostrar <b>desde quando</b> — é a prova que a operadora
     *                        precisa exibir se a Meta ou a ANPD perguntarem, e um booleano sozinho não
     *                        responde isso.
     */
    boolean notifyEmail,
    boolean notifyWhatsapp,
    OffsetDateTime whatsappOptInAt,

    OffsetDateTime createdAt
) {}
