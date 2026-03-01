package br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

public record CreateBlacklistEntryRequest(
        @NotBlank @Size(max = 100) String brand,
        @Size(max = 100) String model,
        @Size(max = 255) String reason
) {}
