package br.com.starprotecaoai.starprotecaoapi.seller.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.CreateSellerRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.UpdateSellerUnitsRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Cobre os 2 P1 do módulo seller e a sincronia lotação↔acesso:
 * - create com e-mail de User existente: rejeita SEM ecoar PII, sem reaproveitar/conceder role;
 * - updateUnits: flush entre o delete e os inserts (evita 409 por ordem de flush do Hibernate).
 * - updateUnits: o acesso (user_unit_assignments) acompanha a lotação — mover o vendedor não deixa
 *   acesso à unidade antiga.
 */
@ExtendWith(MockitoExtension.class)
class SellerServiceTest {

    @Mock SellerRepository sellerRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock UserUnitAssignmentRepository userUnitAssignmentRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;
    @Mock PasswordEncoder passwordEncoder;

    @InjectMocks SellerService service;

    private final UUID tenantId = UUID.randomUUID();

    private CreateSellerRequest request(String email) {
        return new CreateSellerRequest("Novo Vendedor", email, "11999998888", "senha12345", "Vendedor");
    }

    @Test
    void create_existingUserFromAnotherTenant_rejectedWithoutLeakingPii() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        User victim = User.builder().email("vitima@outrotenant.com")
                .fullName("Vítima Doutro Tenant").phone("11912345678").build();
        when(userRepository.findByEmail("vitima@outrotenant.com")).thenReturn(Optional.of(victim));
        when(sellerRepository.findByUserIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(tenantId, request("vitima@outrotenant.com")))
                .isInstanceOf(IllegalArgumentException.class)
                .satisfies(ex -> {
                    // mensagem genérica — nunca ecoa nome/telefone do usuário existente
                    assertThat(ex.getMessage()).doesNotContain("Vítima Doutro Tenant");
                    assertThat(ex.getMessage()).doesNotContain("11912345678");
                });

        // não reaproveita o User nem concede role/seller
        verify(userRepository, never()).save(any());
        verify(userTenantRoleRepository, never()).save(any());
        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_alreadySellerInThisTenant_rejects() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(userRepository.findByEmail(any())).thenReturn(Optional.of(User.builder().email("x@x.com").build()));
        when(sellerRepository.findByUserIdAndTenantId(any(), eq(tenantId)))
                .thenReturn(Optional.of(mock(Seller.class)));

        assertThatThrownBy(() -> service.create(tenantId, request("x@x.com")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Já existe um vendedor");

        verify(sellerRepository, never()).saveAndFlush(any());
    }

    @Test
    void create_newEmail_createsUserRoleAndSeller() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(userRepository.findByEmail("novo@x.com")).thenReturn(Optional.empty());
        when(passwordEncoder.encode(any())).thenReturn("hash");
        when(userRepository.save(any(User.class))).thenAnswer(i -> i.getArgument(0));
        when(userTenantRoleRepository.existsByUserIdAndTenantId(any(), any())).thenReturn(false);
        when(sellerRepository.saveAndFlush(any(Seller.class))).thenAnswer(i -> i.getArgument(0));

        var res = service.create(tenantId, request("novo@x.com"));

        assertThat(res.name()).isEqualTo("Novo Vendedor");
        verify(userRepository).save(any(User.class));
        verify(userTenantRoleRepository).save(any());
        verify(sellerRepository).saveAndFlush(any(Seller.class));
    }

    @Test
    void updateUnits_flushesBetweenDeleteAndInsert() {
        UUID sellerId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        User user = User.builder().email("s@x.com").fullName("Seller").build();
        Seller seller = Seller.builder().user(user).status(SellerStatus.VACATION).build();
        when(sellerRepository.findByIdAndTenantId(sellerId, tenantId)).thenReturn(Optional.of(seller));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));

        service.updateUnits(tenantId, sellerId, new UpdateSellerUnitsRequest(List.of(unitId)));

        // DELETE → flush → INSERT: sem o flush, o INSERT do par (seller,unit) colidiria com o UNIQUE
        var inOrder = inOrder(sellerUnitAssignmentRepository);
        inOrder.verify(sellerUnitAssignmentRepository).deleteAllBySellerId(sellerId);
        inOrder.verify(sellerUnitAssignmentRepository).flush();
        inOrder.verify(sellerUnitAssignmentRepository).save(any());
    }

    @Test
    void updateUnits_movesUserAccessAlongWithSellerUnits() {
        UUID sellerId = UUID.randomUUID();
        UUID oldUnitId = UUID.randomUUID();
        UUID newUnitId = UUID.randomUUID();
        UUID keptUnitId = UUID.randomUUID();
        User user = User.builder().email("s@x.com").fullName("Seller").build();
        Seller seller = Seller.builder().user(user).status(SellerStatus.ACTIVE).build();
        Unit oldUnit = mock(Unit.class);
        when(oldUnit.getId()).thenReturn(oldUnitId);
        Unit newUnit = mock(Unit.class);
        when(newUnit.getId()).thenReturn(newUnitId);
        Unit keptUnit = mock(Unit.class);
        when(keptUnit.getId()).thenReturn(keptUnitId);
        when(sellerRepository.findByIdAndTenantId(sellerId, tenantId)).thenReturn(Optional.of(seller));
        when(unitRepository.findByIdAndTenantId(newUnitId, tenantId)).thenReturn(Optional.of(newUnit));
        when(unitRepository.findByIdAndTenantId(keptUnitId, tenantId)).thenReturn(Optional.of(keptUnit));
        UserUnitAssignment oldAccess = UserUnitAssignment.builder().user(user).unit(oldUnit).tenantId(tenantId).build();
        UserUnitAssignment keptAccess = UserUnitAssignment.builder().user(user).unit(keptUnit).tenantId(tenantId).build();
        when(userUnitAssignmentRepository.findAllByUserIdAndTenantId(any(), eq(tenantId)))
                .thenReturn(List.of(oldAccess, keptAccess));

        service.updateUnits(tenantId, sellerId, new UpdateSellerUnitsRequest(List.of(newUnitId, keptUnitId)));

        verify(userUnitAssignmentRepository).delete(oldAccess);
        verify(userUnitAssignmentRepository, never()).delete(keptAccess);
        var captor = ArgumentCaptor.forClass(UserUnitAssignment.class);
        verify(userUnitAssignmentRepository).save(captor.capture());
        assertThat(captor.getValue().getUnit()).isSameAs(newUnit);
    }
}
