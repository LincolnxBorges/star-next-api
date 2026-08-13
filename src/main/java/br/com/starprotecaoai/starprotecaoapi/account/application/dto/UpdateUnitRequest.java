package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateUnitRequest(
    @Size(max = 255) String name,
    @Size(max = 512) String address,
    @Size(max = 100) String city,
    @Size(max = 2) String state,
    // Contato da filial para a landing; string vazia limpa o campo e restaura o fallback do tenant.
    @Size(max = 20) String phone,
    @Size(max = 255) String email,
    // Pixel da filial; string vazia limpa e restaura a herança da operadora.
    @Size(max = 32) String metaPixelId,
    @Size(max = 32) String gaMeasurementId,
    Boolean active,
    // WhatsApp Flows — Phone Number ID do número registrado na WABA do tenant
    @Size(max = 64) String whatsappPhoneNumberId,
    Boolean whatsappEnabled
) {}
