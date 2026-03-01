package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.UUID;

public record SellerPerformance(
    UUID sellerId,
    String sellerName,
    long quotationsAssigned,
    long quotationsConverted,
    double conversionRate,
    int goalTarget,
    long goalAchieved,
    double goalProgress
) {}
