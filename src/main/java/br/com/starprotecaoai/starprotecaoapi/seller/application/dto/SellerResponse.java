package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

public record SellerResponse(
        UUID id,
        UUID userId,
        String name,
        String email,
        String phone,
        SellerStatus status,
        String cargo,
        List<UUID> unitIds,
        boolean notifyEmail,
        boolean notifyWhatsapp,
        OffsetDateTime lastAssignmentAt,
        int assignmentCount,
        String deactivationReason,
        OffsetDateTime deactivatedAt,
        OffsetDateTime createdAt
) {}
