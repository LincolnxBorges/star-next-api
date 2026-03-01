package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.RoundRobinMethod;

import java.util.List;
import java.util.UUID;

public record RoundRobinConfigResponse(
        ConfigResponse config,
        List<QueueEntry> queue
) {
    public record ConfigResponse(
            UUID id,
            RoundRobinMethod method,
            Integer pendingLeadLimit,
            boolean skipOverloaded,
            boolean notifyWhenAllOverloaded
    ) {}

    public record QueueEntry(
            UUID sellerId,
            String name,
            Integer position,
            boolean isNext
    ) {}
}
