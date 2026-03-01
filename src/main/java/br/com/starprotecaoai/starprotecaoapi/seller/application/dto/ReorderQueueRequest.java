package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import jakarta.validation.constraints.NotNull;

import java.util.List;
import java.util.UUID;

public record ReorderQueueRequest(
        @NotNull List<UUID> sellerIds
) {}
