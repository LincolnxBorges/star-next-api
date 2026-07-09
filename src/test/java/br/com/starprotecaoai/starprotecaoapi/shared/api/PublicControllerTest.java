package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.api.PublicController.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cobre o P1 da auditoria: o endpoint público de cotação recomputa veículo + pricing no servidor
 * e NÃO usa valores monetários enviados pelo cliente.
 */
@ExtendWith(MockitoExtension.class)
class PublicControllerTest {

    @Mock private UnitRepository unitRepository;
    @Mock private QuotationService quotationService;
    @Mock private VehicleLookupService vehicleLookupService;

    @InjectMocks private PublicController controller;

    private final UUID unitId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private PublicQuotationRequest request() {
        return new PublicQuotationRequest(
                "João Lead", "joao@example.com", "11999998888",
                "01001000", "Rua A", "100", null, "Centro", "São Paulo", "SP",
                "ABC1D23", UsageType.PARTICULAR, null);
    }

    private void stubUnit() {
        Tenant tenant = mock(Tenant.class);
        lenient().when(tenant.getId()).thenReturn(tenantId);
        Unit unit = mock(Unit.class);
        lenient().when(unit.getTenant()).thenReturn(tenant);
        when(unitRepository.findById(unitId)).thenReturn(Optional.of(unit));
    }

    @Test
    void createQuotation_usesServerComputedVehicleAndPricing() {
        stubUnit();
        VehicleResponse vehicle = new VehicleResponse(
                "ABC1D23", "VW", "Gol", "2020",
                new BigDecimal("42540.00"), "004278-1", "FLEX", "Prata",
                VehicleCategory.NORMAL, UsageType.PARTICULAR);
        PricingCalculationResult pricing = new PricingCalculationResult(
                new BigDecimal("189.90"), new BigDecimal("1000.00"),
                new BigDecimal("850.80"), new BigDecimal("680.64"));
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.success(vehicle, pricing));
        when(quotationService.create(any(), any(), any(), any())).thenReturn(null);

        controller.createQuotation(unitId, request());

        ArgumentCaptor<CreateQuotationRequest> captor = ArgumentCaptor.forClass(CreateQuotationRequest.class);
        verify(quotationService).create(eq(tenantId), eq(unitId), isNull(), captor.capture());
        CreateQuotationRequest sent = captor.getValue();

        // Valores autoritativos do lookup — não do payload
        assertThat(sent.fipeValue()).isEqualByComparingTo("42540.00");
        assertThat(sent.monthlyFee()).isEqualByComparingTo("189.90");
        assertThat(sent.adesao()).isEqualByComparingTo("850.80");
        assertThat(sent.adesaoComDesconto()).isEqualByComparingTo("680.64");
        assertThat(sent.participationQuota()).isEqualByComparingTo("1000.00");
        assertThat(sent.category()).isEqualTo(VehicleCategory.NORMAL);
        assertThat(sent.brand()).isEqualTo("VW");
    }

    @Test
    void createQuotation_lookupFailure_isRejected() {
        stubUnit();
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.error(
                        VehicleLookupError.BLACKLISTED, "Veículo está na lista de restrições", false));

        assertThatThrownBy(() -> controller.createQuotation(unitId, request()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("restrições");
    }
}
