package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ReorderQueueRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.RoundRobinConfigRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.mockito.Mockito.*;

/**
 * Round-robin com ordem manual: assignNextSeller escolhe pela posição e rotaciona o escolhido para o
 * fim da fila; reorderQueue exige o conjunto exato da fila ativa (sem duplicatas nem subconjunto).
 */
@ExtendWith(MockitoExtension.class)
class RoundRobinServiceTest {

    @Mock RoundRobinConfigRepository roundRobinConfigRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock SellerRepository sellerRepository;
    @Mock UnitRepository unitRepository;
    @Mock QuotationRepository quotationRepository;

    @InjectMocks RoundRobinService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @Test
    void assignPicksByPositionAndRotatesSelectedToBack() {
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(mock(Unit.class)));
        when(roundRobinConfigRepository.findByUnitId(unitId)).thenReturn(Optional.empty()); // sem skipOverloaded

        Seller sellerA = mock(Seller.class);
        SellerUnitAssignment first = mock(SellerUnitAssignment.class);
        when(first.getSeller()).thenReturn(sellerA);
        SellerUnitAssignment second = mock(SellerUnitAssignment.class); // nunca acessado (para no primeiro)

        when(sellerUnitAssignmentRepository.findActiveInRoundRobinOrder(unitId))
                .thenReturn(List.of(first, second));
        when(sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(unitId)).thenReturn(2);

        Seller result = service.assignNextSeller(tenantId, unitId);

        assertSame(sellerA, result);
        // o escolhido é enviado para o fim da fila (posição max + 1)
        verify(first).setRoundRobinPosition(3);
        verify(sellerUnitAssignmentRepository).save(first);
        verify(sellerRepository).save(sellerA);
    }

    @Test
    void reorderRejectsDuplicateSellerIds() {
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(mock(Unit.class)));
        UUID x = UUID.randomUUID();

        assertThatThrownBy(() -> service.reorderQueue(tenantId, unitId, new ReorderQueueRequest(List.of(x, x))))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void reorderRejectsSubsetOfActiveQueue() {
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(mock(Unit.class)));
        UUID x = UUID.randomUUID();
        UUID y = UUID.randomUUID();

        Seller sx = mock(Seller.class);
        when(sx.getId()).thenReturn(x);
        Seller sy = mock(Seller.class);
        when(sy.getId()).thenReturn(y);
        SellerUnitAssignment ax = mock(SellerUnitAssignment.class);
        when(ax.getSeller()).thenReturn(sx);
        SellerUnitAssignment ay = mock(SellerUnitAssignment.class);
        when(ay.getSeller()).thenReturn(sy);
        when(sellerUnitAssignmentRepository.findActiveWithPositionOrdered(unitId)).thenReturn(List.of(ax, ay));

        // envia só x (falta y) → deve rejeitar
        assertThatThrownBy(() -> service.reorderQueue(tenantId, unitId, new ReorderQueueRequest(List.of(x))))
                .isInstanceOf(IllegalArgumentException.class);
    }
}
