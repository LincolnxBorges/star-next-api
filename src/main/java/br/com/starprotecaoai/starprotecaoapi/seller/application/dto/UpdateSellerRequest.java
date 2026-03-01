package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import jakarta.validation.constraints.Size;

public record UpdateSellerRequest(
        @Size(max = 100) String cargo,
        Boolean notifyEmail,
        Boolean notifyWhatsapp
) {}
