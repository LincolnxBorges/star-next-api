package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import jakarta.validation.constraints.NotEmpty;

import java.util.List;
import java.util.UUID;

public record UpdateSellerUnitsRequest(
        @NotEmpty List<UUID> unitIds
) {}
