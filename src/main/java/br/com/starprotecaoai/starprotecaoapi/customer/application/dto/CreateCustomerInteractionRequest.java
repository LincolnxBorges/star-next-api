package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionResult;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.InteractionType;
import jakarta.validation.constraints.NotNull;

import java.time.OffsetDateTime;

public record CreateCustomerInteractionRequest(
    @NotNull InteractionType type,
    InteractionResult result,
    String description,
    OffsetDateTime scheduledFollowUp
) {}
