package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import java.util.List;
import java.util.UUID;

public record RoundRobinConfigResponse(
        ConfigResponse config,
        List<QueueEntry> queue
) {
    public record ConfigResponse(
            UUID id,
            Integer pendingLeadLimit,
            boolean skipOverloaded
    ) {}

    public record QueueEntry(
            UUID sellerId,
            String name,
            Integer position,
            boolean isNext
    ) {}
}
