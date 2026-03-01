package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import jakarta.validation.constraints.NotNull;

public record ChangeSellerStatusRequest(
        @NotNull SellerStatus status,
        String reason
) {}
