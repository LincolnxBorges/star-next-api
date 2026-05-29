package br.com.starprotecaoai.starprotecaoapi.account.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateUnitRequest(
    @Size(max = 255) String name,
    @Size(max = 512) String address,
    @Size(max = 100) String city,
    @Size(max = 2) String state,
    Boolean active,
    // WhatsApp Flows — Phone Number ID do número registrado na WABA do tenant
    @Size(max = 64) String whatsappPhoneNumberId,
    Boolean whatsappEnabled
) {}
