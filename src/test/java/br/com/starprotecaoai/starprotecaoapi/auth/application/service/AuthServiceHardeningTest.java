package br.com.starprotecaoai.starprotecaoapi.auth.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.LoginRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtConfig;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.InvalidCredentialsException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Endurecimento do auth: (1) login não vaza existência/status da conta antes da senha (roda bcrypt até
 * para e-mail inexistente, e o status só é revelado após a senha correta); (2) logout é escopado ao
 * tenant da sessão, não revoga todas as sessões do usuário.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceHardeningTest {

    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock UserUnitAssignmentRepository userUnitAssignmentRepository;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock JwtTokenProvider jwtTokenProvider;
    @Mock JwtConfig jwtConfig;
    @Mock PasswordEncoder passwordEncoder;

    @InjectMocks AuthService authService;

    @BeforeEach
    void setUp() {
        // @PostConstruct não roda sob @InjectMocks — injeta o hash decoy manualmente.
        ReflectionTestUtils.setField(authService, "decoyPasswordHash", "decoy-hash");
    }

    @Test
    void unknownEmailStillRunsBcryptAgainstDecoy() {
        when(userRepository.findByEmail("nao@existe.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("nao@existe.com", "x", null)))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Email ou senha inválidos");

        // Prova que bcrypt roda mesmo sem usuário (contra o decoy) — sem oráculo de timing/enumeração.
        verify(passwordEncoder).matches("x", "decoy-hash");
    }

    @Test
    void disabledAccountNotRevealedOnWrongPassword() {
        User user = User.builder().email("owner@x.com").passwordHash("hash").active(false).build();
        when(userRepository.findByEmail("owner@x.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("errada", "hash")).thenReturn(false);

        // Senha errada em conta desativada → mensagem genérica, não revela que a conta existe/está inativa.
        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@x.com", "errada", UUID.randomUUID())))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Email ou senha inválidos");
    }

    @Test
    void disabledAccountRevealedOnlyAfterCorrectPassword() {
        User user = User.builder().email("owner@x.com").passwordHash("hash").active(false).build();
        when(userRepository.findByEmail("owner@x.com")).thenReturn(Optional.of(user));
        when(passwordEncoder.matches("certa", "hash")).thenReturn(true);

        // Só com a senha correta o status "desativado" é revelado (atacante sem a senha não distingue).
        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@x.com", "certa", UUID.randomUUID())))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessage("Conta de usuário desativada");
    }

    @Test
    void logoutIsScopedToCurrentTenant() {
        UUID userId = UUID.randomUUID();
        UUID tenantId = UUID.randomUUID();

        authService.logout(userId, tenantId);

        verify(refreshTokenRepository).revokeAllByUserIdAndTenantId(userId, tenantId);
        verify(refreshTokenRepository, never()).revokeAllByUserId(any());
    }
}
