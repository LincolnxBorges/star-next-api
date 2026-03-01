package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionResult;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionType;

import java.time.OffsetDateTime;
import java.util.UUID;

public record CustomerInteractionResponse(
    UUID id,
    UUID customerId,
    UUID authorId,
    InteractionType type,
    InteractionResult result,
    String description,
    OffsetDateTime scheduledFollowUp,
    OffsetDateTime createdAt
) {}
