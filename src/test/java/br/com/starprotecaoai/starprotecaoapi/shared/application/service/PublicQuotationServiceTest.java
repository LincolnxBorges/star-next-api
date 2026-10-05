package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CaptureLeadRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.LeadService;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicFunnelResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.EnumSource;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.*;

/**
 * Funil público: recomputa veículo + pricing no servidor (não confia no payload) e resolve a unidade
 * sempre pelo PAR (tenantId, unitId) — unidade de outro tenant, filial desativada ou operadora
 * suspensa fecham o funil com 404 (gate G1 da landing pública).
 */
@ExtendWith(MockitoExtension.class)
class PublicQuotationServiceTest {

    @Mock private UnitRepository unitRepository;
    @Mock private QuotationService quotationService;
    @Mock private LeadService leadService;
    @Mock private VehicleLookupService vehicleLookupService;

    @InjectMocks private PublicQuotationService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private PublicQuotationRequest request() {
        return new PublicQuotationRequest(
                "João Lead", "joao@example.com", "11999998888",
                "01001000", "Rua A", "100", null, "Centro", "São Paulo", "SP",
                "ABC1D23", UsageType.PARTICULAR, null,
                "google", "cpc", "verao-2026", null, null, null);
    }

    private void stubActiveUnit() {
        Tenant tenant = mock(Tenant.class);
        lenient().when(tenant.getId()).thenReturn(tenantId);
        Unit unit = mock(Unit.class);
        lenient().when(unit.getTenant()).thenReturn(tenant);
        when(unitRepository.findActiveByIdAndActiveTenant(unitId, tenantId)).thenReturn(Optional.of(unit));
    }

    @Test
    void createQuotationUsesServerComputedVehicleAndPricing() {
        stubActiveUnit();
        VehicleResponse vehicle = new VehicleResponse(
                "ABC1D23", "VW", "Gol", "2020",
                new BigDecimal("42540.00"), "004278-1", "FLEX", "Prata",
                VehicleCategory.NORMAL, UsageType.PARTICULAR);
        PricingCalculationResult pricing = new PricingCalculationResult(
                new BigDecimal("189.90"), new BigDecimal("1000.00"),
                new BigDecimal("850.80"), new BigDecimal("680.64"),
                new BigDecimal("2.00"), new BigDecimal("20.00"));
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.success(vehicle, pricing));
        when(quotationService.create(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(null);

        service.createQuotation(tenantId, unitId, request());

        ArgumentCaptor<CreateQuotationRequest> captor = ArgumentCaptor.forClass(CreateQuotationRequest.class);
        ArgumentCaptor<TrafficOrigin> originCaptor = ArgumentCaptor.forClass(TrafficOrigin.class);
        verify(quotationService).create(eq(tenantId), eq(unitId), isNull(), captor.capture(), originCaptor.capture(),
                eq(false));
        CreateQuotationRequest sent = captor.getValue();

        // Valores autoritativos do lookup — não do payload
        assertThat(sent.fipeValue()).isEqualByComparingTo("42540.00");
        assertThat(sent.monthlyFee()).isEqualByComparingTo("189.90");
        assertThat(sent.participationQuota()).isEqualByComparingTo("1000.00");
        assertThat(sent.category()).isEqualTo(VehicleCategory.NORMAL);
        assertThat(sent.brand()).isEqualTo("VW");

        // Origem vem do ENDPOINT, não do corpo — o payload público não tem campo `source`.
        assertThat(originCaptor.getValue().source()).isEqualTo(QuotationSource.LANDING_PUBLICA);
        assertThat(originCaptor.getValue().utmCampaign()).isEqualTo("verao-2026");
    }

    /**
     * A landing manda {@code null} quando o e-mail fica vazio, mas um chamador direto manda {@code ""}
     * — e o endpoint é anônimo, então os dois chegam. Com o antigo {@code != null}, o {@code ""} passava
     * batido e virava o e-mail fixo que o placeholder existe para evitar: o
     * {@code findOrCreateByEmail} casaria o MESMO {@code Customer} a cada chamada e leads distintos
     * colapsariam num associado só, com cotações de pessoas diferentes penduradas nele.
     */
    @Test
    void blankEmailGetsAUniquePlaceholder_justLikeNull() {
        stubActiveUnit();
        VehicleResponse vehicle = new VehicleResponse(
                "ABC1D23", "VW", "Gol", "2020",
                new BigDecimal("42540.00"), "004278-1", "FLEX", "Prata",
                VehicleCategory.NORMAL, UsageType.PARTICULAR);
        PricingCalculationResult pricing = new PricingCalculationResult(
                new BigDecimal("189.90"), new BigDecimal("1000.00"),
                new BigDecimal("850.80"), new BigDecimal("680.64"),
                new BigDecimal("2.00"), new BigDecimal("20.00"));
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.success(vehicle, pricing));
        when(quotationService.create(any(), any(), any(), any(), any(), anyBoolean())).thenReturn(null);

        service.createQuotation(tenantId, unitId, requestWithEmail(""));
        service.createQuotation(tenantId, unitId, requestWithEmail("   "));
        service.createQuotation(tenantId, unitId, requestWithEmail(null));

        ArgumentCaptor<CreateQuotationRequest> captor = ArgumentCaptor.forClass(CreateQuotationRequest.class);
        verify(quotationService, times(3))
                .create(eq(tenantId), eq(unitId), isNull(), captor.capture(), any(), eq(false));

        assertThat(captor.getAllValues())
                .extracting(CreateQuotationRequest::customerEmail)
                .allSatisfy(email -> assertThat(email).endsWith("@semcadastro.invalid"))
                // O ponto: três chamadas, três e-mails DISTINTOS — nada de colapsar no mesmo Customer.
                .doesNotHaveDuplicates();
    }

    private PublicQuotationRequest requestWithEmail(String email) {
        PublicQuotationRequest base = request();
        return new PublicQuotationRequest(
                base.customerName(), email, base.customerPhone(),
                base.cep(), base.street(), base.number(), base.complement(),
                base.neighborhood(), base.city(), base.state(),
                base.plate(), base.usageType(), base.clientCategory(),
                base.utmSource(), base.utmMedium(), base.utmCampaign(),
                base.utmContent(), base.utmTerm(), base.whatsappOptIn());
    }

    /**
     * {@code BLACKLISTED} é o único erro com {@code saveAsLead = false}: não se promete atendimento a
     * quem a unidade decidiu não atender. Continua sendo 400, sem captura.
     */
    @Test
    void blacklistedIsRejectedAndCapturesNoLead() {
        stubActiveUnit();
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.error(
                        VehicleLookupError.BLACKLISTED, "Veículo está na lista de restrições", false));

        assertThatThrownBy(() -> service.createQuotation(tenantId, unitId, request()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("restrições");

        verifyNoInteractions(leadService, quotationService);
    }

    /**
     * Os quatro erros com {@code saveAsLead = true} capturam o contato em vez de descartá-lo. Antes
     * disso, {@code OVER_LIMIT} — lead qualificado, carro caro — virava 400 e ia para o lixo.
     */
    @ParameterizedTest(name = "{0} captura lead em vez de 400")
    @EnumSource(value = VehicleLookupError.class, names = {"NOT_FOUND", "OVER_LIMIT", "API_ERROR", "FIPE_NOT_FOUND"})
    void saveAsLeadErrorsCaptureTheContact(VehicleLookupError error) {
        stubActiveUnit();
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.error(error, "não deu para cotar", true));

        PublicFunnelResponse response = service.createQuotation(tenantId, unitId, request());

        assertThat(response.outcome()).isEqualTo(PublicFunnelResponse.Outcome.LEAD);
        assertThat(response.quotation()).isNull();
        assertThat(response.lead().reason()).isEqualTo(error);

        ArgumentCaptor<CaptureLeadRequest> captor = ArgumentCaptor.forClass(CaptureLeadRequest.class);
        verify(leadService).capture(eq(tenantId), eq(unitId), captor.capture());
        assertThat(captor.getValue().customerName()).isEqualTo("João Lead");
        assertThat(captor.getValue().plate()).isEqualTo("ABC1D23");
        assertThat(captor.getValue().lookupError()).isEqualTo(error);

        // Lead sem preço NÃO vira cotação — é o motivo de a entidade existir.
        verifyNoInteractions(quotationService);
    }

    /**
     * {@code OVER_LIMIT} e {@code FIPE_NOT_FOUND} chegam com veículo resolvido; o lead precisa herdar
     * esses dados, senão o vendedor liga sem saber de que carro se trata.
     */
    @Test
    void leadInheritsVehicleDataWhenTheLookupResolvedIt() {
        stubActiveUnit();
        VehicleResponse vehicle = new VehicleResponse(
                "ABC1D23", "BMW", "X5", "2023",
                new BigDecimal("450000.00"), "004278-1", "FLEX", "Preto",
                VehicleCategory.NORMAL, UsageType.PARTICULAR);
        when(vehicleLookupService.lookup(eq(tenantId), eq(unitId), any()))
                .thenReturn(VehicleLookupResponse.errorWithVehicle(
                        VehicleLookupError.OVER_LIMIT, "Acima do limite", true, vehicle));

        service.createQuotation(tenantId, unitId, request());

        ArgumentCaptor<CaptureLeadRequest> captor = ArgumentCaptor.forClass(CaptureLeadRequest.class);
        verify(leadService).capture(any(), any(), captor.capture());
        assertThat(captor.getValue().vehicle()).isNotNull();
        assertThat(captor.getValue().vehicle().brand()).isEqualTo("BMW");
        assertThat(captor.getValue().vehicle().fipeValue()).isEqualByComparingTo("450000.00");
    }

    /**
     * Cobre os três casos que o finder escopado colapsa numa resposta só: unidade inativa, tenant
     * inativo e unidade que não pertence ao tenant. Todos devolvem {@code Optional.empty()} e viram
     * 404 — a query nunca chega a materializar a unidade alheia.
     */
    @Test
    void createQuotationOnUnresolvableUnitIsRejected() {
        when(unitRepository.findActiveByIdAndActiveTenant(unitId, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createQuotation(tenantId, unitId, request()))
                .isInstanceOf(EntityNotFoundException.class);

        verifyNoInteractions(quotationService, leadService);
    }

    /**
     * Gate G1: {@code unitId} do tenant A + {@code tenantId} do tenant B não pode criar nada. O
     * isolamento é a própria consulta — o service nunca busca a unidade só por id.
     */
    @Test
    void createQuotationWithUnitFromAnotherTenantIsRejected() {
        UUID otherTenantId = UUID.randomUUID();
        when(unitRepository.findActiveByIdAndActiveTenant(unitId, otherTenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.createQuotation(otherTenantId, unitId, request()))
                .isInstanceOf(EntityNotFoundException.class);

        verify(unitRepository).findActiveByIdAndActiveTenant(unitId, otherTenantId);
        verifyNoInteractions(quotationService, leadService, vehicleLookupService);
    }

    @Test
    void getUnitBySlugIsScopedToTenant() {
        String slug = "matriz";
        when(unitRepository.findActiveBySlugAndActiveTenant(slug, tenantId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.getUnitBySlug(tenantId, slug))
                .isInstanceOf(EntityNotFoundException.class);

        // O finder ambíguo por slug-sem-tenant foi removido do repositório; o único caminho é este.
        verify(unitRepository).findActiveBySlugAndActiveTenant(slug, tenantId);
    }
}
