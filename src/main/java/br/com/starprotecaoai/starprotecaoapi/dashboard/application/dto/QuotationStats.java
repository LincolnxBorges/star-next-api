package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.Map;

public record QuotationStats(
    long total,
    Map<String, Long> byStatus,
    double conversionRate
) {}
