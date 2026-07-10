package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ChangeSellerStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.event.SellerStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * changeStatus segue o padrão do projeto: valida a transição (rejeita no-op mesmo→mesmo, que
 * reembaralhava a fila) e publica SellerStatusChangedEvent para a auditoria.
 */
@ExtendWith(MockitoExtension.class)
class SellerServiceChangeStatusTest {

    @Mock SellerRepository sellerRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock UserUnitAssignmentRepository userUnitAssignmentRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;
    @Mock PasswordEncoder passwordEncoder;
    @Mock ApplicationEventPublisher eventPublisher;

    @InjectMocks SellerService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    @Test
    void sameStatusTransitionIsRejectedWithoutSaveOrEvent() {
        Seller seller = mock(Seller.class);
        when(seller.getStatus()).thenReturn(SellerStatus.ACTIVE);
        when(sellerRepository.findByIdAndTenantId(sellerId, tenantId)).thenReturn(Optional.of(seller));

        assertThatThrownBy(() -> service.changeStatus(tenantId, sellerId,
                new ChangeSellerStatusRequest(SellerStatus.ACTIVE, null)))
                .isInstanceOf(IllegalArgumentException.class);

        verify(sellerRepository, never()).save(any());
        verify(eventPublisher, never()).publishEvent(any());
    }

    @Test
    void activeToInactivePublishesStatusChangedEvent() {
        Seller seller = mock(Seller.class);
        when(seller.getId()).thenReturn(sellerId);
        when(seller.getStatus()).thenReturn(SellerStatus.ACTIVE);
        when(seller.getUser()).thenReturn(mock(User.class));
        when(sellerRepository.findByIdAndTenantId(sellerId, tenantId)).thenReturn(Optional.of(seller));
        when(sellerRepository.save(seller)).thenReturn(seller);

        service.changeStatus(tenantId, sellerId,
                new ChangeSellerStatusRequest(SellerStatus.INACTIVE, "saiu da empresa"));

        verify(eventPublisher).publishEvent(
                new SellerStatusChangedEvent(sellerId, SellerStatus.ACTIVE, SellerStatus.INACTIVE, tenantId));
    }
}
