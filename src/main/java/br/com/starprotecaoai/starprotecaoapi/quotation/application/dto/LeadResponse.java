package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Lead como o painel o enxerga. Espelha a forma de {@link QuotationResponse} (sumários aninhados) para
 * que a tela de leads não pareça um recurso de outra aplicação.
 *
 * <p>{@code vehicle} e {@code seller} podem vir {@code null}: só {@code OVER_LIMIT} e
 * {@code FIPE_NOT_FOUND} trazem veículo resolvido, e a unidade pode não ter vendedor na fila do
 * round-robin no momento da captura.
 */
public record LeadResponse(
        UUID id,
        LeadStatus status,
        VehicleLookupError lookupError,
        String plate,
        ContactSummary contact,
        AddressSummary address,
        VehicleSummary vehicle,
        SellerSummary seller,
        OriginSummary origin,
        String discardReason,
        OffsetDateTime createdAt
) {
    public record ContactSummary(String name, String email, String phone) {}

    public record AddressSummary(String cep, String street, String number, String complement,
                                 String neighborhood, String city, String state) {}

    public record VehicleSummary(String brand, String model, String year,
                                 BigDecimal fipeValue, String fipeCode) {}

    public record SellerSummary(UUID id, String name) {}

    /** Mesma forma do {@link QuotationResponse.OriginSummary} — a tela de leads lê os dois igual. */
    public record OriginSummary(QuotationSource source, String utmSource, String utmMedium,
                                String utmCampaign, String utmContent, String utmTerm) {}
}
