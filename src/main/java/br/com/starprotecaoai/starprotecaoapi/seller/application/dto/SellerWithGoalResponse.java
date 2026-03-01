package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;

import java.util.UUID;

public record SellerWithGoalResponse(
        UUID id,
        String name,
        String email,
        SellerStatus status,
        GoalResponse goal
) {
    public record GoalResponse(
            UUID id,
            int targetAccepted,
            int month,
            int year
    ) {}
}
