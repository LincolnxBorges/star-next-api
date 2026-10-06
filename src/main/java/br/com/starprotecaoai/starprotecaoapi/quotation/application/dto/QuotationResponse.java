package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

public record QuotationResponse(
    UUID id,
    QuotationStatus status,
    CustomerSummary customer,
    VehicleSummary vehicle,
    PricingSummary pricing,
    SellerSummary seller,
    OriginSummary origin,
    String notes,
    String rejectionReason,
    OffsetDateTime expiresAt,
    OffsetDateTime createdAt
) {
    public record CustomerSummary(UUID id, String name, String email, String phone) {}

    public record VehicleSummary(String plate, String brand, String model, String year,
                                  BigDecimal fipeValue, String fipeCode, VehicleCategory category) {}

    /**
     * {@code adhesionFee}/{@code adhesionFeeDiscounted} são {@code null} quando não há adesão;
     * {@code participationRate}/{@code adhesionDiscount}, em cotações anteriores à V58.
     */
    public record PricingSummary(BigDecimal monthlyFee, BigDecimal adhesionFee,
                                  BigDecimal adhesionFeeDiscounted, BigDecimal participationAmount,
                                  BigDecimal participationRate, BigDecimal adhesionDiscount) {}

    public record SellerSummary(UUID id, String name) {}

    /**
     * Origem do funil. Existe para responder "esta unidade ainda converte?" e "de qual campanha veio
     * isto?" — um funil que zera é o alerta de que algo quebrou no caminho do cliente.
     */
    public record OriginSummary(QuotationSource source, String utmSource, String utmMedium,
                                String utmCampaign, String utmContent, String utmTerm) {}
}
