package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialSummaryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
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
import java.util.List;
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

    private Object[] aggRow(FinancialEntryStatus status, FinancialDirection direction, String amount, long count) {
        return new Object[]{status, direction, new BigDecimal(amount), count};
    }

    private CustomUserDetails userWithRole(String role) {
        CustomUserDetails details = mock(CustomUserDetails.class);
        when(details.getRole()).thenReturn(role);
        return details;
    }

    @Test
    void summaryComputesHeadlineTotalsExcludingCancelled() {
        OffsetDateTime start = OffsetDateTime.now().minusDays(30);
        OffsetDateTime end = OffsetDateTime.now();
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of(
                aggRow(FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "1000.00", 2),
                aggRow(FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "200.00", 1),
                aggRow(FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "150.00", 1),
                aggRow(FinancialEntryStatus.PAGO, FinancialDirection.DESPESA, "300.00", 1),
                aggRow(FinancialEntryStatus.CANCELADO, FinancialDirection.RECEITA, "999.00", 1)));

        FinancialSummaryResponse s = service.summary(unitId, start, end, userWithRole("ADMIN"));

        assertThat(s.totalReceitas()).isEqualByComparingTo("1000.00");
        assertThat(s.totalDespesas()).isEqualByComparingTo("300.00");
        assertThat(s.saldo()).isEqualByComparingTo("700.00");
        assertThat(s.aReceber()).isEqualByComparingTo("350.00");   // PENDENTE 200 + VENCIDO 150
        assertThat(s.vencido()).isEqualByComparingTo("150.00");
        assertThat(s.count()).isEqualTo(6);

        // byStatus inclui CANCELADO; PAGO soma receita + despesa
        assertThat(s.byStatus().get("PAGO")).isEqualByComparingTo("1300.00");
        assertThat(s.byStatus().get("CANCELADO")).isEqualByComparingTo("999.00");
        // byDirection exclui CANCELADO
        assertThat(s.byDirection().get("RECEITA")).isEqualByComparingTo("1350.00"); // 1000 + 200 + 150
        assertThat(s.byDirection().get("DESPESA")).isEqualByComparingTo("300.00");
    }

    @Test
    void summaryFillsZerosWhenNoEntries() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of());

        FinancialSummaryResponse s = service.summary(unitId,
                OffsetDateTime.now().minusDays(1), OffsetDateTime.now(), userWithRole("MANAGER"));

        assertThat(s.count()).isZero();
        assertThat(s.saldo()).isEqualByComparingTo("0");
        // todas as chaves de enum presentes, zeradas
        assertThat(s.byStatus()).containsOnlyKeys("PENDENTE", "PAGO", "CANCELADO", "VENCIDO");
        assertThat(s.byStatus().values()).allSatisfy(v -> assertThat(v).isEqualByComparingTo("0"));
        assertThat(s.byDirection()).containsOnlyKeys("RECEITA", "DESPESA");
    }

    @Test
    void summaryForSellerUsesSellerScopedQuery() {
        UUID userId = UUID.randomUUID();
        UUID sellerId = UUID.randomUUID();
        CustomUserDetails seller = mock(CustomUserDetails.class);
        when(seller.getRole()).thenReturn("SELLER");
        when(seller.getUserId()).thenReturn(userId);
        when(seller.getTenantId()).thenReturn(tenantId);
        Seller sellerEntity = mock(Seller.class);
        when(sellerEntity.getId()).thenReturn(sellerId);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(sellerEntity));
        when(financialEntryRepository.aggregateByUnitAndSeller(eq(unitId), eq(sellerId), any(), any()))
                .thenReturn(List.of());

        service.summary(unitId, OffsetDateTime.now().minusDays(1), OffsetDateTime.now(), seller);

        verify(financialEntryRepository).aggregateByUnitAndSeller(eq(unitId), eq(sellerId), any(), any());
        verify(financialEntryRepository, never()).aggregateByUnit(any(), any(), any());
    }
}
