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
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.crypto.password.PasswordEncoder;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.when;

/**
 * Falha de autenticação no login vira {@link InvalidCredentialsException} (→ 401 no handler),
 * não mais {@link IllegalArgumentException} (400). Mensagem genérica em ambos os casos
 * (e-mail inexistente e senha errada) — não distingue os dois p/ o cliente.
 */
@ExtendWith(MockitoExtension.class)
class AuthServiceLoginFailureTest {

    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock UserUnitAssignmentRepository userUnitAssignmentRepository;
    @Mock RefreshTokenRepository refreshTokenRepository;
    @Mock JwtTokenProvider jwtTokenProvider;
    @Mock JwtConfig jwtConfig;
    @Mock PasswordEncoder passwordEncoder;

    @InjectMocks AuthService authService;

    @Test
    void unknownEmail_throwsInvalidCredentials() {
        when(userRepository.findByEmail("nao@existe.com")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> authService.login(new LoginRequest("nao@existe.com", "x", null)))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Email ou senha inválidos");
    }

    @Test
    void wrongPassword_throwsInvalidCredentials() {
        User user = User.builder().email("owner@x.com").passwordHash("hash").active(true).build();
        when(userRepository.findByEmail("owner@x.com")).thenReturn(Optional.of(user));
        lenient().when(passwordEncoder.matches(any(), any())).thenReturn(false);

        assertThatThrownBy(() -> authService.login(new LoginRequest("owner@x.com", "errada", UUID.randomUUID())))
                .isInstanceOf(InvalidCredentialsException.class)
                .hasMessage("Email ou senha inválidos");
    }
}
