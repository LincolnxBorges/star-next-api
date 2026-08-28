package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CaptureLeadRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateLeadStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Lead;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.LeadRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.mockito.ArgumentCaptor;
import org.mockito.ArgumentMatchers;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Máquina de estados do lead. O que ela protege: um lead que o vendedor não pode marcar como
 * trabalhado vira lista que só cresce, e um descarte sem motivo vira cemitério sem diagnóstico.
 */
@ExtendWith(MockitoExtension.class)
class LeadServiceTest {

    @Mock private LeadRepository leadRepository;
    @Mock private SellerRepository sellerRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;
    @Mock private SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock private RoundRobinService roundRobinService;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private LeadService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID leadId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private CustomUserDetails manager() {
        return new CustomUserDetails(UUID.randomUUID(), "gestor@example.com", "",
                tenantId, "MANAGER", List.of(unitId), true, false);
    }

    /** {@code BaseEntity} não expõe {@code setId} (só {@code @Getter}) — daí a reflexão. */
    private Lead leadWith(LeadStatus status) {
        Tenant tenant = new Tenant();
        ReflectionTestUtils.setField(tenant, "id", tenantId);
        Unit unit = new Unit();
        ReflectionTestUtils.setField(unit, "id", unitId);

        Lead lead = Lead.builder()
                .tenant(tenant)
                .unit(unit)
                .customerName("Maria Lead")
                .customerPhone("11999998888")
                .plate("ABC1D23")
                .lookupError(VehicleLookupError.OVER_LIMIT)
                .status(status)
                .build();
        ReflectionTestUtils.setField(lead, "id", leadId);
        return lead;
    }

    private void stubLead(LeadStatus status) {
        when(leadRepository.findOne(ArgumentMatchers.<Specification<Lead>>any()))
                .thenReturn(Optional.of(leadWith(status)));
        lenient().when(leadRepository.save(any(Lead.class))).thenAnswer(i -> i.getArgument(0));
    }

    private CaptureLeadRequest captureRequest() {
        return new CaptureLeadRequest(
                "Maria Lead", null, "11999998888",
                "01001000", "Rua A", "1", null, "Centro", "São Paulo", "SP",
                "ABC1D23", VehicleLookupError.API_ERROR, null,
                TrafficOrigin.landing("google", "cpc", "verao-2026", null, null));
    }

    private void stubTenantAndUnit() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
        when(leadRepository.save(any(Lead.class))).thenAnswer(i -> i.getArgument(0));
    }

    /**
     * Fila de round-robin vazia <b>não</b> pode abortar a captura — perder o contato por falta de
     * vendedor é exatamente o desperdício que a feature existe para evitar.
     *
     * <p>E a fila é <b>consultada</b>, não deixada estourar: {@code assignNextSeller} participa da mesma
     * transação, então uma exceção lá marcaria a transação como rollback-only e o commit falharia
     * mesmo com {@code catch} — o lead seria perdido com 500. Este teste trava esse desenho.
     */
    @Test
    void captureWithoutSellerWhenRoundRobinQueueIsEmpty() {
        stubTenantAndUnit();
        when(sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId)).thenReturn(List.of());

        Lead lead = service.capture(tenantId, unitId, captureRequest());

        assertThat(lead.getSeller()).isNull();
        assertThat(lead.getStatus()).isEqualTo(LeadStatus.NOVO);
        assertThat(lead.getCustomerName()).isEqualTo("Maria Lead");
        assertThat(lead.getLookupError()).isEqualTo(VehicleLookupError.API_ERROR);
        // Origem gravada: sem ela, lead da landing e lead de outro canal ficam indistinguíveis.
        assertThat(lead.getSource()).isEqualTo(QuotationSource.LANDING_PUBLICA);
        assertThat(lead.getUtmCampaign()).isEqualTo("verao-2026");
        // Não chega a pedir vendedor: nada de exceção para absorver.
        verify(roundRobinService, never()).assignNextSeller(any(), any());
        verify(leadRepository).save(any(Lead.class));
    }

    @Test
    void captureAssignsSellerWhenQueueHasOne() {
        stubTenantAndUnit();
        // O LeadCapturedEvent materializa nome/e-mail/telefone do vendedor (o listener é @Async e roda
        // fora da transação), então o fixture precisa do User por trás — como em produção, onde
        // Seller.user é nullable = false.
        User user = new User();
        user.setFullName("João Vendedor");
        user.setEmail("joao@op.com.br");
        user.setPhone("11988887777");
        Seller seller = new Seller();
        seller.setUser(user);
        when(sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId))
                .thenReturn(List.of(new SellerUnitAssignment()));
        when(roundRobinService.assignNextSeller(tenantId, unitId)).thenReturn(seller);

        Lead lead = service.capture(tenantId, unitId, captureRequest());

        assertThat(lead.getSeller()).isSameAs(seller);
    }

    @ParameterizedTest(name = "{0} → {1} é permitida")
    @CsvSource({
            "NOVO, EM_CONTATO",
            "NOVO, CONVERTIDO",   // atalho deliberado: quem fecha no 1º contato não paga clique extra
            "NOVO, DESCARTADO",
            "EM_CONTATO, CONVERTIDO",
            "EM_CONTATO, DESCARTADO"
    })
    void allowedTransitions(LeadStatus from, LeadStatus to) {
        stubLead(from);

        var response = service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(to, "motivo qualquer"), manager());

        assertThat(response.status()).isEqualTo(to);
    }

    @ParameterizedTest(name = "{0} → {1} é rejeitada")
    @CsvSource({
            "CONVERTIDO, EM_CONTATO",
            "CONVERTIDO, DESCARTADO",
            "DESCARTADO, NOVO",
            "DESCARTADO, CONVERTIDO",
            "EM_CONTATO, NOVO"      // não se "desanda" um lead já contatado
    })
    void terminalAndBackwardTransitionsAreRejected(LeadStatus from, LeadStatus to) {
        stubLead(from);

        assertThatThrownBy(() -> service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(to, "motivo"), manager()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid status transition");

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void discardWithoutReasonIsRejected() {
        stubLead(LeadStatus.NOVO);

        assertThatThrownBy(() -> service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(LeadStatus.DESCARTADO, "   "), manager()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Motivo do descarte");

        verifyNoInteractions(eventPublisher);
    }

    @Test
    void discardStoresTheReason() {
        stubLead(LeadStatus.EM_CONTATO);

        var response = service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(LeadStatus.DESCARTADO, "Já tem proteção"), manager());

        assertThat(response.status()).isEqualTo(LeadStatus.DESCARTADO);
        assertThat(response.discardReason()).isEqualTo("Já tem proteção");
    }

    /** Efeito colateral (auditoria, notificação) entra por listener — o service só publica. */
    @Test
    void publishesEventWithOldAndNewStatus() {
        stubLead(LeadStatus.NOVO);

        service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(LeadStatus.EM_CONTATO, null), manager());

        ArgumentCaptor<LeadStatusChangedEvent> captor =
                ArgumentCaptor.forClass(LeadStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        LeadStatusChangedEvent event = captor.getValue();

        assertThat(event.leadId()).isEqualTo(leadId);
        assertThat(event.oldStatus()).isEqualTo(LeadStatus.NOVO);
        assertThat(event.newStatus()).isEqualTo(LeadStatus.EM_CONTATO);
        assertThat(event.tenantId()).isEqualTo(tenantId);
        assertThat(event.unitId()).isEqualTo(unitId);
        assertThat(event.vehiclePlate()).isEqualTo("ABC1D23");
        // Lead sem vendedor na fila do round-robin: o evento carrega nulos e o listener não notifica.
        assertThat(event.sellerId()).isNull();
        assertThat(event.sellerUserId()).isNull();
    }

    /**
     * O contato do vendedor é materializado <b>dentro</b> da transação. O listener de notificação é
     * {@code @Async} e, com {@code open-in-view=false}, carregar {@code Seller} → {@code User} do
     * outro lado estouraria com {@code LazyInitializationException}.
     *
     * <p>O {@code sellerUserId} viaja junto porque é ele — e não o {@code sellerId} — que se compara
     * com o {@code actorUserId} na guarda de auto-notificação: são entidades diferentes, e confundi-las
     * faria a guarda nunca disparar.
     */
    @Test
    void publishesEventWithTheSellerContactMaterialized() {
        UUID sellerId = UUID.randomUUID();
        UUID sellerUserId = UUID.randomUUID();

        User sellerUser = User.builder()
                .email("joao@op.com.br").passwordHash("x").fullName("João Vendedor").phone("11988887777")
                .build();
        ReflectionTestUtils.setField(sellerUser, "id", sellerUserId);
        Seller seller = Seller.builder().user(sellerUser).notifyEmail(true).notifyWhatsapp(false).build();
        ReflectionTestUtils.setField(seller, "id", sellerId);

        Lead lead = leadWith(LeadStatus.NOVO);
        lead.setSeller(seller);
        when(leadRepository.findOne(ArgumentMatchers.<Specification<Lead>>any())).thenReturn(Optional.of(lead));
        lenient().when(leadRepository.save(any(Lead.class))).thenAnswer(i -> i.getArgument(0));

        CustomUserDetails actor = manager();
        service.updateStatus(unitId, leadId, new UpdateLeadStatusRequest(LeadStatus.EM_CONTATO, null), actor);

        ArgumentCaptor<LeadStatusChangedEvent> captor =
                ArgumentCaptor.forClass(LeadStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        LeadStatusChangedEvent event = captor.getValue();

        assertThat(event.sellerId()).isEqualTo(sellerId);
        assertThat(event.sellerUserId()).isEqualTo(sellerUserId);
        assertThat(event.sellerName()).isEqualTo("João Vendedor");
        assertThat(event.sellerEmail()).isEqualTo("joao@op.com.br");
        assertThat(event.sellerPhone()).isEqualTo("11988887777");
        assertThat(event.sellerNotifyEmail()).isTrue();
        assertThat(event.sellerNotifyWhatsapp()).isFalse();
        assertThat(event.actorUserId()).isEqualTo(actor.getUserId());
    }

    /** Lead fora do escopo da unidade (ou de outro vendedor, para SELLER) não é carregado. */
    @Test
    void leadOutOfScopeIsNotFound() {
        when(leadRepository.findOne(ArgumentMatchers.<Specification<Lead>>any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(unitId, leadId,
                new UpdateLeadStatusRequest(LeadStatus.EM_CONTATO, null), manager()))
                .isInstanceOf(EntityNotFoundException.class);

        verify(leadRepository, never()).save(any());
        verifyNoInteractions(eventPublisher);
    }
}
