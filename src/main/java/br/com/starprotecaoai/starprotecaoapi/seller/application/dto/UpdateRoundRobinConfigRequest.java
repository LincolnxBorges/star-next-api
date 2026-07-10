package br.com.starprotecaoai.starprotecaoapi.seller.application.dto;

public record UpdateRoundRobinConfigRequest(
        Integer pendingLeadLimit,
        Boolean skipOverloaded
) {}
