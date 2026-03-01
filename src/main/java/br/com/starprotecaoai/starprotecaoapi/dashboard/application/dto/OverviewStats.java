package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

public record OverviewStats(
    long activeContracts,
    long pendingQuotations,
    long openSinistros,
    long totalCustomers
) {}
