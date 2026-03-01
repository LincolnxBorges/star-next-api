package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.List;

public record DashboardResponse(
    PeriodInfo period,
    OverviewStats overview,
    QuotationStats quotations,
    SinistroStats sinistros,
    List<SellerPerformance> sellers
) {}
