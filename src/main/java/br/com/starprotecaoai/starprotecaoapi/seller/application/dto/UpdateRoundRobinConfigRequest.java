package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.RoundRobinMethod;

public record UpdateRoundRobinConfigRequest(
        RoundRobinMethod method,
        Integer pendingLeadLimit,
        Boolean skipOverloaded,
        Boolean notifyWhenAllOverloaded
) {}
