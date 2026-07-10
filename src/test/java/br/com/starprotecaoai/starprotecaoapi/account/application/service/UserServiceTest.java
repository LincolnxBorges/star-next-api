package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateUserRequest;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Cobre a semântica membership-scoped do UserService (P1 de account):
 * - create com e-mail de User de outro tenant: rejeita sem ecoar PII;
 * - create com membership inativa: reativa (fim do beco-sem-saída do remove);
 * - update de `active`: escopa à membership, nunca ao User global.
 */
@ExtendWith(MockitoExtension.class)
class UserServiceTest {

    @Mock UserRepository userRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock PasswordEncoder passwordEncoder;

    @InjectMocks UserService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();

    private CreateUserRequest createRequest(String email) {
        return new CreateUserRequest(email, "senha12345", "Fulano", "11999998888", TenantRole.SELLER);
    }

    @Test
    void create_existingUserFromAnotherTenant_rejectedWithoutLeakingPii() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        User victim = User.builder().email("vitima@outro.com").fullName("Vítima Doutro").phone("11912345678").build();
        when(userRepository.findByEmail("vitima@outro.com")).thenReturn(Optional.of(victim));
        when(userTenantRoleRepository.findByUserIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.create(tenantId, createRequest("vitima@outro.com")))
                .isInstanceOf(IllegalArgumentException.class)
                .satisfies(ex -> {
                    assertThat(ex.getMessage()).doesNotContain("Vítima Doutro");
                    assertThat(ex.getMessage()).doesNotContain("11912345678");
                });

        verify(userTenantRoleRepository, never()).save(any());
    }

    @Test
    void create_inactiveMembership_isReactivated() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        User user = User.builder().email("volta@x.com").fullName("Retornado").build();
        UserTenantRole inactive = UserTenantRole.builder().user(user).role(TenantRole.SELLER).active(false).build();
        when(userRepository.findByEmail("volta@x.com")).thenReturn(Optional.of(user));
        when(userTenantRoleRepository.findByUserIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.of(inactive));

        var res = service.create(tenantId, createRequest("volta@x.com"));

        assertThat(inactive.isActive()).isTrue();
        assertThat(res.active()).isTrue();
        verify(userTenantRoleRepository).save(inactive);
        verify(userRepository, never()).save(any()); // não cria novo User
    }

    @Test
    void create_activeMembership_rejects() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        User user = User.builder().email("x@x.com").build();
        UserTenantRole active = UserTenantRole.builder().user(user).role(TenantRole.SELLER).active(true).build();
        when(userRepository.findByEmail("x@x.com")).thenReturn(Optional.of(user));
        when(userTenantRoleRepository.findByUserIdAndTenantId(any(), eq(tenantId))).thenReturn(Optional.of(active));

        assertThatThrownBy(() -> service.create(tenantId, createRequest("x@x.com")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("já é membro");
    }

    @Test
    void update_activeFlag_scopesToMembershipNotGlobalUser() {
        User user = spy(User.builder().email("m@x.com").fullName("Maria").active(true).build());
        UserTenantRole membership = UserTenantRole.builder().user(user).role(TenantRole.ADMIN).active(true).build();
        when(userTenantRoleRepository.findByUserIdAndTenantIdAndActiveTrue(userId, tenantId))
                .thenReturn(Optional.of(membership));

        var res = service.update(tenantId, userId, new UpdateUserRequest(null, null, false));

        // desativa a membership deste tenant, nunca o User global (que bloquearia todos os tenants)
        assertThat(membership.isActive()).isFalse();
        verify(user, never()).setActive(anyBoolean());
        assertThat(res.active()).isFalse();
    }
}
