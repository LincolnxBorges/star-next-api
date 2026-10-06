package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerInteractionService;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerService;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.entity.PricingRule;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import jakarta.validation.Validation;
import jakarta.validation.Validator;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * O preço da cotação é decidido no servidor (decisão D4, opção A do plano de precificação): participação
 * sempre FIPE × taxa do tenant e desconto sempre do tenant; mensalidade e adesão da regra quando existe;
 * sem regra, só gestão informa preço. Antes, o {@code create} gravava o que viesse no corpo.
 */
@ExtendWith(MockitoExtension.class)
class QuotationServicePricingTest {

    @Mock QuotationRepository quotationRepository;
    @Mock CustomerService customerService;
    @Mock CustomerRepository customerRepository;
    @Mock VehicleService vehicleService;
    @Mock RoundRobinService roundRobinService;
    @Mock CustomerInteractionService interactionService;
    @Mock SellerRepository sellerRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;
    @Mock ApplicationEventPublisher eventPublisher;
    @Mock PricingRuleService pricingRuleService;

    @InjectMocks QuotationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private static final BigDecimal FIPE = new BigDecimal("40109.00");

    /** Corpo com preço forjado: mensalidade R$ 1,00 e adesão R$ 0,00. */
    private static CreateQuotationRequest request(String monthlyFee, String adhesionFee) {
        return new CreateQuotationRequest(
                "Fulano", "fulano@example.com", "11999998888", null,
                new CreateCustomerAddressRequest("01001000", "Rua A", "1", null, "Centro", "São Paulo", "SP"),
                "ABC1D23", "TOYOTA", "ETIOS SD XLS", "2014",
                FIPE, "002120-3", "FLEX", "Prata",
                VehicleCategory.NORMAL, UsageType.PARTICULAR,
                monthlyFee == null ? null : new BigDecimal(monthlyFee),
                adhesionFee == null ? null : new BigDecimal(adhesionFee),
                null, null, null);
    }

    /** Adesão com 20% de desconto; participação = FIPE × 2% (802,18). */
    private static PricingCalculationResult pricing(String monthlyFee, String adhesionFee) {
        BigDecimal fee = adhesionFee == null ? null : new BigDecimal(adhesionFee);
        return new PricingCalculationResult(
                new BigDecimal(monthlyFee), fee,
                fee == null ? null : fee.multiply(new BigDecimal("0.80")).setScale(2),
                new BigDecimal("802.18"),
                new BigDecimal("2.00"), new BigDecimal("20.00"));
    }

    private void stubTenantAndUnit() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
    }

    /** O resto do create (associado, veículo, vendedor) só precisa não estourar. */
    private void stubRestOfCreate() {
        when(customerService.findOrCreateByEmail(any(), any(), any(), any())).thenReturn(mock(CustomerResponse.class));
        when(customerRepository.findByIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.of(mock(Customer.class)));
        when(vehicleService.create(any(), any(), any())).thenReturn(mock(Vehicle.class));
        Seller seller = mock(Seller.class);
        when(seller.getUser()).thenReturn(mock(User.class));
        when(roundRobinService.assignNextSeller(tenantId, unitId)).thenReturn(seller);
        when(quotationRepository.save(any(Quotation.class))).thenAnswer(i -> i.getArgument(0));
    }

    private Quotation savedQuotation() {
        ArgumentCaptor<Quotation> captor = ArgumentCaptor.forClass(Quotation.class);
        verify(quotationRepository).save(captor.capture());
        return captor.getValue();
    }

    @Test
    void comRegra_mensalidadeEAdesaoVemDaRegra_eOCorpoEIgnorado() {
        stubTenantAndUnit();
        stubRestOfCreate();
        PricingRule rule = mock(PricingRule.class);
        when(pricingRuleService.findMatchingRule(unitId, VehicleCategory.NORMAL, FIPE)).thenReturn(Optional.of(rule));
        when(pricingRuleService.calculatePricing(tenantId, rule, FIPE)).thenReturn(pricing("190.00", "1500.00"));

        // SELLER (sem preço manual) mandando mensalidade forjada.
        service.create(tenantId, unitId, null, request("1.00", "0.00"), TrafficOrigin.manual(), false);

        Quotation q = savedQuotation();
        assertThat(q.getMonthlyFee()).isEqualByComparingTo("190.00");
        assertThat(q.getAdhesionFee()).isEqualByComparingTo("1500.00");
        assertThat(q.getParticipationAmount()).isEqualByComparingTo("802.18");
        assertThat(q.getAdhesionFeeDiscounted()).isEqualByComparingTo("1200.00");
        verify(pricingRuleService, never()).calculatePricing(any(), any(BigDecimal.class), any(), any());
    }

    @Test
    void gravaOSnapshotDasTaxasUsadas() {
        stubTenantAndUnit();
        stubRestOfCreate();
        PricingRule rule = mock(PricingRule.class);
        when(pricingRuleService.findMatchingRule(unitId, VehicleCategory.NORMAL, FIPE)).thenReturn(Optional.of(rule));
        when(pricingRuleService.calculatePricing(tenantId, rule, FIPE)).thenReturn(pricing("190.00", "1500.00"));

        var response = service.create(tenantId, unitId, null, request(null, null), TrafficOrigin.manual(), true);

        Quotation q = savedQuotation();
        assertThat(q.getParticipationRate()).isEqualByComparingTo("2.00");
        assertThat(q.getAdhesionDiscount()).isEqualByComparingTo("20.00");
        assertThat(response.pricing().participationRate()).isEqualByComparingTo("2.00");
        assertThat(response.pricing().adhesionDiscount()).isEqualByComparingTo("20.00");
    }

    @Test
    void semRegra_semPermissaoDePrecoManual_recusaAntesDeCriarAssociadoOuVeiculo() {
        stubTenantAndUnit();
        when(pricingRuleService.findMatchingRule(unitId, VehicleCategory.NORMAL, FIPE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(tenantId, unitId, null, request("1.00", "0.00"),
                TrafficOrigin.manual(), false))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nenhuma regra de preço");

        verifyNoInteractions(customerService, vehicleService, quotationRepository);
    }

    @Test
    void semRegra_gestaoSemMensalidade_recusa() {
        stubTenantAndUnit();
        when(pricingRuleService.findMatchingRule(unitId, VehicleCategory.NORMAL, FIPE)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(tenantId, unitId, null, request(null, null),
                TrafficOrigin.manual(), true))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("informe a mensalidade");

        verifyNoInteractions(customerService, vehicleService, quotationRepository);
    }

    @Test
    void semRegra_gestaoInformaMensalidadeEAdesao_eAParticipacaoAindaECalculadaPeloServidor() {
        stubTenantAndUnit();
        stubRestOfCreate();
        when(pricingRuleService.findMatchingRule(unitId, VehicleCategory.NORMAL, FIPE)).thenReturn(Optional.empty());
        when(pricingRuleService.calculatePricing(tenantId, new BigDecimal("210.00"), new BigDecimal("1200.00"), FIPE))
                .thenReturn(pricing("210.00", "1200.00"));

        service.create(tenantId, unitId, null, request("210.00", "1200.00"), TrafficOrigin.manual(), true);

        Quotation q = savedQuotation();
        assertThat(q.getMonthlyFee()).isEqualByComparingTo("210.00");
        assertThat(q.getAdhesionFee()).isEqualByComparingTo("1200.00");
        assertThat(q.getAdhesionFeeDiscounted()).isEqualByComparingTo("960.00");
        assertThat(q.getParticipationAmount()).isEqualByComparingTo("802.18");
    }

    @Test
    void beanValidation_recusaPrecoNegativo() {
        try (var factory = Validation.buildDefaultValidatorFactory()) {
            Validator validator = factory.getValidator();

            assertThat(validator.validate(request("-1.00", null)))
                    .extracting(v -> v.getPropertyPath().toString()).contains("monthlyFee");
            assertThat(validator.validate(request("190.00", "-0.01")))
                    .extracting(v -> v.getPropertyPath().toString()).contains("adhesionFee");
            // Sem regra, mensalidade nula é decisão do service (400 com mensagem), não do Bean Validation.
            assertThat(validator.validate(request(null, null)))
                    .extracting(v -> v.getPropertyPath().toString())
                    .doesNotContain("monthlyFee", "adhesionFee");
        }
    }
}
