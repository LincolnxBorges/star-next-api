package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.pricing.domain.repository.PricingRuleRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * O vínculo usuário↔unidade (acesso) precisa arrastar a lotação do vendedor (seller_unit_assignments),
 * que é o que a lista de vendedores da unidade e o rodízio leem. Bug: trocar a unidade em /usuarios
 * deixava o vendedor na unidade antiga.
 */
@ExtendWith(MockitoExtension.class)
class UserUnitServiceTest {

    @Mock UserUnitAssignmentRepository assignmentRepository;
    @Mock UserRepository userRepository;
    @Mock UnitRepository unitRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock PricingRuleRepository pricingRuleRepository;
    @Mock SellerRepository sellerRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;

    @InjectMocks UserUnitService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    private Unit stubAssignable() {
        Unit unit = mock(Unit.class);
        when(unit.getId()).thenReturn(unitId);
        when(userTenantRoleRepository.existsByUserIdAndTenantId(userId, tenantId)).thenReturn(true);
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(unit));
        when(userRepository.findById(userId)).thenReturn(Optional.of(new User()));
        return unit;
    }

    private Seller seller(SellerStatus status) {
        Seller seller = mock(Seller.class);
        when(seller.getId()).thenReturn(sellerId);
        lenient().when(seller.getStatus()).thenReturn(status);
        return seller;
    }

    @Test
    void assign_userIsActiveSeller_alsoAddsSellerToUnitAtEndOfRoundRobin() {
        Unit unit = stubAssignable();
        Seller seller = seller(SellerStatus.ACTIVE);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));
        when(sellerUnitAssignmentRepository.findMaxRoundRobinPositionByUnitId(unitId)).thenReturn(3);

        service.assign(tenantId, userId, unitId);

        var captor = ArgumentCaptor.forClass(SellerUnitAssignment.class);
        verify(sellerUnitAssignmentRepository).save(captor.capture());
        assertThat(captor.getValue().getSeller()).isSameAs(seller);
        assertThat(captor.getValue().getUnit()).isSameAs(unit);
        assertThat(captor.getValue().getRoundRobinPosition()).isEqualTo(4);
    }

    @Test
    void assign_inactiveSeller_addedOutsideRoundRobin() {
        stubAssignable();
        Seller seller = seller(SellerStatus.INACTIVE);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));

        service.assign(tenantId, userId, unitId);

        var captor = ArgumentCaptor.forClass(SellerUnitAssignment.class);
        verify(sellerUnitAssignmentRepository).save(captor.capture());
        assertThat(captor.getValue().getRoundRobinPosition()).isNull();
    }

    @Test
    void assign_sellerAlreadyInUnit_noDuplicate() {
        stubAssignable();
        Seller seller = seller(SellerStatus.ACTIVE);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));
        when(sellerUnitAssignmentRepository.existsBySellerIdAndUnitId(sellerId, unitId)).thenReturn(true);

        service.assign(tenantId, userId, unitId);

        verify(sellerUnitAssignmentRepository, never()).save(any());
    }

    @Test
    void assign_userIsNotSeller_touchesOnlyAccess() {
        stubAssignable();
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.empty());

        service.assign(tenantId, userId, unitId);

        verify(assignmentRepository).save(any(UserUnitAssignment.class));
        verifyNoInteractions(sellerUnitAssignmentRepository);
    }

    @Test
    void remove_userIsSeller_alsoRemovesSellerFromUnit() {
        UserUnitAssignment access = UserUnitAssignment.builder().tenantId(tenantId).build();
        when(assignmentRepository.findByUserIdAndUnitId(userId, unitId)).thenReturn(Optional.of(access));
        Seller seller = seller(SellerStatus.ACTIVE);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));
        SellerUnitAssignment lotacao = SellerUnitAssignment.builder().build();
        when(sellerUnitAssignmentRepository.findBySellerIdAndUnitId(sellerId, unitId)).thenReturn(Optional.of(lotacao));

        service.remove(tenantId, userId, unitId);

        verify(assignmentRepository).delete(access);
        verify(sellerUnitAssignmentRepository).delete(lotacao);
    }
}
