package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.Map;

public record SinistroStats(
    long open,
    Map<String, Long> byStatus
) {}
