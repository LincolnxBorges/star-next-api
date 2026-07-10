package br.com.starprotecaoai.starprotecaoapi.auth.application.service;

import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.RefreshTokenRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.entity.RefreshToken;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtConfig;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.InvalidCredentialsException;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cobre a detecção de reuso de refresh token (BCP de rotação OAuth 2.1): apresentar um token JÁ
 * revogado revoga toda a família de tokens do usuário; já a corrida de rotação concorrente
 * (revokeIfActive == 0) apenas rejeita, sem revogar em cascata (double-submit legítimo).
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceRefreshReuseTest {

    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock UserUnitAssignmentRepository userUnitAssignmentRepository;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock JwtTokenProvider jwtTokenProvider;
    @Mock JwtConfig jwtConfig;
    @Mock PasswordEncoder passwordEncoder;

    @InjectMocks AuthService authService;

    private final UUID userId = UUID.randomUUID();

    @Test
    void reuseOfRevokedToken_revokesEntireFamily() {
        RefreshToken revoked = RefreshToken.builder()
                .userId(userId)
                .tokenHash("h")
                .expiresAt(OffsetDateTime.now().plusDays(7))
                .revoked(true)
                .build();
        when(refreshTokenRepository.findByTokenHash(any())).thenReturn(Optional.of(revoked));

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest("roubado")))
                .isInstanceOf(InvalidCredentialsException.class);

        verify(refreshTokenRepository).revokeAllByUserId(userId);
    }

    @Test
    void concurrentRotationRace_rejectsWithoutRevokingFamily() {
        RefreshToken active = RefreshToken.builder()
                .userId(userId)
                .tokenHash("h")
                .expiresAt(OffsetDateTime.now().plusDays(7))
                .revoked(false)
                .build();
        when(refreshTokenRepository.findByTokenHash(any())).thenReturn(Optional.of(active));
        // outra requisição /refresh concorrente já revogou entre o read e o CAS
        when(refreshTokenRepository.revokeIfActive(any())).thenReturn(0);

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest("token")))
                .isInstanceOf(InvalidCredentialsException.class);

        // corrida legítima NÃO deve derrubar todas as sessões do usuário
        verify(refreshTokenRepository, never()).revokeAllByUserId(any());
    }

    @Test
    void deactivatedUser_cannotRefresh() {
        RefreshToken active = RefreshToken.builder()
                .userId(userId)
                .tokenHash("h")
                .expiresAt(OffsetDateTime.now().plusDays(7))
                .revoked(false)
                .build();
        when(refreshTokenRepository.findByTokenHash(any())).thenReturn(Optional.of(active));
        when(refreshTokenRepository.revokeIfActive(any())).thenReturn(1);
        // usuário desativado após emitir o token
        when(userRepository.findById(userId)).thenReturn(Optional.of(
                br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User.builder()
                        .email("x@x.com").active(false).build()));

        assertThatThrownBy(() -> authService.refresh(new RefreshTokenRequest("token")))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessageContaining("desativada");
    }
}
