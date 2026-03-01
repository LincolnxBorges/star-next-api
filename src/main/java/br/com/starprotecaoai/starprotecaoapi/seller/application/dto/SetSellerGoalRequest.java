package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;

import java.util.UUID;

public record SetSellerGoalRequest(
        @NotNull UUID sellerId,
        @NotNull @Min(1) @Max(12) Integer month,
        @NotNull @Min(2020) Integer year,
        @NotNull @Min(0) Integer targetAccepted
) {}
