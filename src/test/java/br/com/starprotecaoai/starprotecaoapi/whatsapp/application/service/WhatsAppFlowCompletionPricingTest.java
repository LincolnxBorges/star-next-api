package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * A conclusão do Flow recomputa preço/FIPE NO SERVIDOR (re-lookup pela placa) e ignora os valores que
 * voltaram do dispositivo do cliente no response_json (P1: pricing round-trip adulterável).
 */
class WhatsAppFlowCompletionPricingTest {

    private final QuotationService quotationService = mock(QuotationService.class);
    private final WhatsAppFlowSessionService sessionService = mock(WhatsAppFlowSessionService.class);
    private final WhatsAppCloudApiClient cloudApiClient = mock(WhatsAppCloudApiClient.class);
    private final VehicleLookupService vehicleLookupService = mock(VehicleLookupService.class);

    private final WhatsAppFlowCompletionService service = new WhatsAppFlowCompletionService(
            quotationService, sessionService, cloudApiClient, new ObjectMapper(), vehicleLookupService);

    @Test
    void completion_recomputesPricingServerSide_ignoringClientValues() {
        UUID tenantId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        Tenant tenant = mock(Tenant.class);
        Unit unit = mock(Unit.class);
        when(tenant.getId()).thenReturn(tenantId);
        when(unit.getId()).thenReturn(unitId);

        // payload com valores ADULTERADOS pelo cliente
        String responseJson = """
                {"flow_token":"tok","nome":"João","placa":"ABC1234","categoria":"NORMAL","tipo_uso":"PARTICULAR",
                 "fipe_value":"1.00","mensalidade_raw":"0.01","adesao_desconto_display":"R$ 0,01"}""";

        when(sessionService.claimForCompletion(eq("tok"), eq(unitId), any())).thenReturn(true);

        // valores AUTORITATIVOS do servidor
        VehicleResponse vehicle = new VehicleResponse("ABC1234", "Fiat", "Uno", "2020",
                new BigDecimal("50000.00"), "001", "Flex", "Prata", VehicleCategory.NORMAL, UsageType.PARTICULAR);
        PricingCalculationResult pricing = new PricingCalculationResult(
                new BigDecimal("189.90"), new BigDecimal("500.00"), new BigDecimal("400.00"), new BigDecimal("1000.00"),
                new BigDecimal("2.00"), new BigDecimal("20.00"));
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.success(vehicle, pricing));

        QuotationResponse created = mock(QuotationResponse.class);
        when(created.id()).thenReturn(UUID.randomUUID());
        when(quotationService.create(eq(tenantId), eq(unitId), isNull(), any(), any(), eq(false)))
                .thenReturn(created);

        service.process(unit, tenant, "5511999998888", responseJson);

        var captor = org.mockito.ArgumentCaptor.forClass(CreateQuotationRequest.class);
        var originCaptor = org.mockito.ArgumentCaptor.forClass(
                br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin.class);
        verify(quotationService).create(eq(tenantId), eq(unitId), isNull(), captor.capture(),
                originCaptor.capture(), eq(false));
        CreateQuotationRequest req = captor.getValue();

        // usa os valores do servidor, não os 1.00 / 0.01 forjados
        assertThat(req.fipeValue()).isEqualByComparingTo("50000.00");
        assertThat(req.monthlyFee()).isEqualByComparingTo("189.90");
        assertThat(req.adhesionFee()).isEqualByComparingTo("500.00");
        verify(vehicleLookupService).lookup(eq(tenantId), eq(unitId), any());
        // Cotação vinda do Flow é carimbada na entrada, não pelo payload do Flow.
        assertThat(originCaptor.getValue().source()).isEqualTo(
                br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource.WHATSAPP_FLOW);
    }

    @Test
    void completion_lookupFails_doesNotCreateQuotation() {
        UUID tenantId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        Tenant tenant = mock(Tenant.class);
        Unit unit = mock(Unit.class);
        when(tenant.getId()).thenReturn(tenantId);
        when(unit.getId()).thenReturn(unitId);

        String responseJson = "{\"flow_token\":\"tok\",\"placa\":\"XYZ0000\"}";
        when(sessionService.claimForCompletion(any(), any(), any())).thenReturn(true);
        when(vehicleLookupService.lookup(any(), any(), any())).thenReturn(
                br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse.error(
                        br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError.FIPE_NOT_FOUND,
                        "não encontrado", true));

        service.process(unit, tenant, "5511999998888", responseJson);

        verify(quotationService, never()).create(any(), any(), any(), any(), any(), anyBoolean());
    }
}
