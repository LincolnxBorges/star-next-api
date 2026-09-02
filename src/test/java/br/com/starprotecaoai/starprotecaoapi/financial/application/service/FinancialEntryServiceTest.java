package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialSummaryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.DateRange;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.event.FinancialEntryStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.context.ApplicationEventPublisher;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.EnumMap;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Teste gerado seguindo a skill star-status-transition-service
 * (references/status-transition-pattern.md) contra o FinancialEntryService real.
 */
@ExtendWith(MockitoExtension.class)
class FinancialEntryServiceTest {

    @Mock private FinancialEntryRepository financialEntryRepository;
    @Mock private FinancialPositionService financialPositionService;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;
    @Mock private ContractRepository contractRepository;
    @Mock private SellerRepository sellerRepository;
    @Mock private ApplicationEventPublisher eventPublisher;

    @InjectMocks private FinancialEntryService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID entryId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();

    private FinancialEntry entryWithStatus(FinancialEntryStatus status, boolean withScope) {
        Tenant tenant = mock(Tenant.class);
        Unit unit = mock(Unit.class);
        if (withScope) {
            when(tenant.getId()).thenReturn(tenantId);
            when(unit.getId()).thenReturn(unitId);
        }
        return FinancialEntry.builder()
                .tenant(tenant)
                .unit(unit)
                .amount(new BigDecimal("100.00"))
                // dueDate no passado: um lançamento só pode ser marcado VENCIDO após o vencimento.
                .dueDate(OffsetDateTime.now().minusDays(1))
                .status(status)
                .build();
    }

    @Test
    void validTransitionSavesAndPublishesEvent() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, true);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PAGO, null));

        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.PAGO);
        assertThat(entry.getPaidAt()).isNotNull(); // efeito condicional do destino PAGO

        ArgumentCaptor<FinancialEntryStatusChangedEvent> captor =
                ArgumentCaptor.forClass(FinancialEntryStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().oldStatus()).isEqualTo(FinancialEntryStatus.PENDENTE);
        assertThat(captor.getValue().newStatus()).isEqualTo(FinancialEntryStatus.PAGO);
        assertThat(captor.getValue().tenantId()).isEqualTo(tenantId);
        assertThat(captor.getValue().unitId()).isEqualTo(unitId);
    }

    @Test
    void invalidTransitionThrowsAndPublishesNothing() {
        // PAGO é terminal: validateStatusTransition cai no default -> false
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PAGO, false);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PENDENTE, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid status transition");

        verifyNoInteractions(eventPublisher);
        verify(financialEntryRepository, never()).save(any());
    }

    @Test
    void cancellationWithoutValidReasonThrows() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, false);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.CANCELADO, "curto")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cancelamento");

        verifyNoInteractions(eventPublisher);
        verify(financialEntryRepository, never()).save(any());
    }

    @Test
    void cancelFromPendingWithValidReasonSetsReasonAndPublishes() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, true);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.CANCELADO, "Cancelamento por duplicidade"));

        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.CANCELADO);
        assertThat(entry.getCancellationReason()).isEqualTo("Cancelamento por duplicidade");
        assertThat(entry.getPaidAt()).isNull();
        verify(eventPublisher).publishEvent(any(FinancialEntryStatusChangedEvent.class));
    }

    @Test
    void pendingToVencidoIsValid() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, true);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.VENCIDO, null));

        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.VENCIDO);
        assertThat(entry.getPaidAt()).isNull(); // não é PAGO
        verify(eventPublisher).publishEvent(any(FinancialEntryStatusChangedEvent.class));
    }

    @Test
    void vencidoToPagoIsValid() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.VENCIDO, true);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PAGO, null));

        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.PAGO);
        assertThat(entry.getPaidAt()).isNotNull();
        verify(eventPublisher).publishEvent(any(FinancialEntryStatusChangedEvent.class));
    }

    @Test
    void pendingToPendingIsInvalid() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, false);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PENDENTE, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Invalid status transition");

        verifyNoInteractions(eventPublisher);
        verify(financialEntryRepository, never()).save(any());
    }

    @Test
    void vencidoToCanceladoIsValid() {
        // Contrato do associado cancelado com mensalidade vencida em aberto — precisa poder cancelar.
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.VENCIDO, true);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.CANCELADO, "Motivo suficientemente longo"));

        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.CANCELADO);
        assertThat(entry.getCancellationReason()).isEqualTo("Motivo suficientemente longo");
        verify(eventPublisher).publishEvent(any(FinancialEntryStatusChangedEvent.class));
    }

    @Test
    void markingVencidoBeforeDueDateThrows() {
        Tenant tenant = mock(Tenant.class);
        Unit unit = mock(Unit.class);
        FinancialEntry entry = FinancialEntry.builder()
                .tenant(tenant).unit(unit)
                .amount(new BigDecimal("100.00")).dueDate(OffsetDateTime.now().plusDays(30))
                .status(FinancialEntryStatus.PENDENTE).build();
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.VENCIDO, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("venceu");

        verifyNoInteractions(eventPublisher);
        verify(financialEntryRepository, never()).save(any());
    }

    @Test
    void cancelWithNullReasonThrows() {
        FinancialEntry entry = entryWithStatus(FinancialEntryStatus.PENDENTE, false);
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.CANCELADO, null)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("cancelamento");

        verifyNoInteractions(eventPublisher);
        verify(financialEntryRepository, never()).save(any());
    }

    @Test
    void eventCarriesContractIdWhenEntryHasContract() {
        Tenant tenant = mock(Tenant.class);
        Unit unit = mock(Unit.class);
        Contract contract = mock(Contract.class);
        UUID contractId = UUID.randomUUID();
        when(tenant.getId()).thenReturn(tenantId);
        when(unit.getId()).thenReturn(unitId);
        when(contract.getId()).thenReturn(contractId);
        FinancialEntry entry = FinancialEntry.builder()
                .tenant(tenant).unit(unit).contract(contract)
                .amount(new BigDecimal("100.00")).dueDate(OffsetDateTime.now().plusDays(5))
                .status(FinancialEntryStatus.PENDENTE).build();
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.of(entry));
        when(financialEntryRepository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PAGO, null));

        ArgumentCaptor<FinancialEntryStatusChangedEvent> captor =
                ArgumentCaptor.forClass(FinancialEntryStatusChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().contractId()).isEqualTo(contractId);
    }

    @Test
    void notFoundThrowsEntityNotFound() {
        when(financialEntryRepository.findByIdAndUnitId(entryId, unitId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.updateStatus(unitId, entryId,
                new UpdateFinancialEntryStatusRequest(FinancialEntryStatus.PAGO, null)))
                .isInstanceOf(EntityNotFoundException.class);

        verifyNoInteractions(eventPublisher);
    }

    // --- summary / KPIs ---

    private CustomUserDetails userWithRole(String role) {
        CustomUserDetails details = mock(CustomUserDetails.class);
        when(details.getRole()).thenReturn(role);
        return details;
    }

    /** Posição de exemplo; os números são os mesmos do FinancialPositionServiceTest. */
    private FinancialPosition position() {
        Map<FinancialEntryStatus, BigDecimal> byStatus = new EnumMap<>(FinancialEntryStatus.class);
        byStatus.put(FinancialEntryStatus.PENDENTE, new BigDecimal("200.00"));
        byStatus.put(FinancialEntryStatus.PAGO, new BigDecimal("1300.00"));
        byStatus.put(FinancialEntryStatus.CANCELADO, new BigDecimal("999.00"));
        byStatus.put(FinancialEntryStatus.VENCIDO, new BigDecimal("150.00"));

        Map<FinancialDirection, BigDecimal> byDirection = new EnumMap<>(FinancialDirection.class);
        byDirection.put(FinancialDirection.RECEITA, new BigDecimal("1350.00"));
        byDirection.put(FinancialDirection.DESPESA, new BigDecimal("300.00"));

        return new FinancialPosition(
                new BigDecimal("1000.00"), new BigDecimal("300.00"), new BigDecimal("700.00"),
                new BigDecimal("350.00"), new BigDecimal("150.00"), byStatus, byDirection, 6);
    }

    /*
     * A aritmética saiu daqui para o FinancialPositionService e é testada lá, no
     * FinancialPositionServiceTest. O que sobra deste lado é o que continua sendo trabalho deste
     * service: resolver o escopo de quem pediu e projetar a posição no DTO da resposta HTTP.
     */

    @Test
    void summaryPassesTheRequestedWindowAndProjectsThePosition() {
        OffsetDateTime start = OffsetDateTime.now().minusDays(30);
        OffsetDateTime end = OffsetDateTime.now();
        when(financialPositionService.ofUnit(eq(unitId), eq(null), any(DateRange.class)))
                .thenReturn(position());

        FinancialSummaryResponse s = service.summary(unitId, start, end, userWithRole("ADMIN"));

        ArgumentCaptor<DateRange> janela = ArgumentCaptor.forClass(DateRange.class);
        verify(financialPositionService).ofUnit(eq(unitId), eq(null), janela.capture());
        assertThat(janela.getValue().start()).isEqualTo(start);
        assertThat(janela.getValue().end()).isEqualTo(end);

        assertThat(s.totalReceitas()).isEqualByComparingTo("1000.00");
        assertThat(s.totalDespesas()).isEqualByComparingTo("300.00");
        assertThat(s.saldo()).isEqualByComparingTo("700.00");
        assertThat(s.aReceber()).isEqualByComparingTo("350.00");
        assertThat(s.vencido()).isEqualByComparingTo("150.00");
        assertThat(s.count()).isEqualTo(6);

        // Os breakdowns viram mapas de chave String, na ordem de declaração do enum — é o formato
        // que o painel já recebe hoje, e o JSON preserva a ordem do LinkedHashMap.
        assertThat(s.byStatus().keySet()).containsExactly("PENDENTE", "PAGO", "CANCELADO", "VENCIDO");
        assertThat(s.byStatus().get("PAGO")).isEqualByComparingTo("1300.00");
        assertThat(s.byStatus().get("CANCELADO")).isEqualByComparingTo("999.00");
        assertThat(s.byDirection().keySet()).containsExactly("RECEITA", "DESPESA");
        assertThat(s.byDirection().get("RECEITA")).isEqualByComparingTo("1350.00");
    }

    @Test
    void summaryForSellerResolvesTheSellerAndScopesToIt() {
        UUID userId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        CustomUserDetails seller = mock(CustomUserDetails.class);
        when(seller.getRole()).thenReturn("SELLER");
        when(seller.getUserId()).thenReturn(userId);
        when(seller.getTenantId()).thenReturn(tenantId);
        Seller sellerEntity = mock(Seller.class);
        when(sellerEntity.getId()).thenReturn(sellerId);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(sellerEntity));
        when(financialPositionService.ofUnit(eq(unitId), eq(sellerId), any(DateRange.class)))
                .thenReturn(position());

        service.summary(unitId, OffsetDateTime.now().minusDays(1), OffsetDateTime.now(), seller);

        verify(financialPositionService).ofUnit(eq(unitId), eq(sellerId), any(DateRange.class));
    }
}
