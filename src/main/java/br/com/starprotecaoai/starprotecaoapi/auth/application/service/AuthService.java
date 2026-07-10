package br.com.starprotecaoai.starprotecaoapi.auth.application.service;

import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.AuthResponse;
import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.LoginRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.application.dto.RefreshTokenRequest;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.entity.RefreshToken;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtConfig;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.InvalidCredentialsException;
import jakarta.annotation.PostConstruct;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.HexFormat;
import java.util.UUID;

@Service
@Slf4j
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final UserUnitAssignmentRepository userUnitAssignmentRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtConfig jwtConfig;
    private final PasswordEncoder passwordEncoder;

    /**
     * Hash bcrypt de decoy, computado uma vez com o próprio encoder. Usado para rodar {@code matches}
     * mesmo quando o e-mail não existe, mantendo o custo (timing) do login igual para e-mail existente
     * e inexistente — sem isso, o findByEmail que falha cedo vira oráculo de enumeração de contas.
     */
    private String decoyPasswordHash;

    @PostConstruct
    void initDecoyHash() {
        this.decoyPasswordHash = passwordEncoder.encode("account-enumeration-decoy");
    }

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email()).orElse(null);

        // Verifica a senha PRIMEIRO (sempre rodando bcrypt, mesmo sem usuário, contra o hash decoy) e
        // com a MESMA mensagem genérica para e-mail inexistente e senha errada — não vaza existência da
        // conta por mensagem nem por timing. O status da conta só é revelado após a senha correta.
        boolean passwordMatches = user != null
                ? passwordEncoder.matches(request.password(), user.getPasswordHash())
                : passwordEncoder.matches(request.password(), decoyPasswordHash);

        if (user == null || !passwordMatches) {
            throw new InvalidCredentialsException("Email ou senha inválidos");
        }

        if (!user.isActive()) {
            throw new IllegalArgumentException("Conta de usuário desativada");
        }

        if (user.isPlatformAdmin() && request.tenantId() == null) {
            return loginAsPlatformAdmin(user);
        }

        return loginAsTenantUser(user, request.tenantId());
    }

    private AuthResponse loginAsPlatformAdmin(User user) {
        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(), user.getEmail(), null,
                "PLATFORM_ADMIN", null, true
        );

        String rawRefreshToken = jwtTokenProvider.generateRefreshToken();
        saveRefreshToken(rawRefreshToken, user.getId(), null);

        return new AuthResponse(accessToken, rawRefreshToken,
                user.getId(), null, "PLATFORM_ADMIN");
    }

    private AuthResponse loginAsTenantUser(User user, UUID tenantId) {
        if (tenantId == null) {
            throw new IllegalArgumentException("Credenciais inválidas");
        }

        UserTenantRole membership = userTenantRoleRepository
                .findByUserIdAndTenantId(user.getId(), tenantId)
                .orElseThrow(() -> new IllegalArgumentException("Usuário não pertence a este tenant"));

        if (!membership.isActive()) {
            throw new IllegalArgumentException("Acesso desativado para este tenant");
        }

        // Tenant suspenso (ex.: inadimplência) barra login e refresh de todos os seus usuários.
        if (!membership.getTenant().isActive()) {
            throw new IllegalArgumentException("Tenant desativado");
        }

        var unitIds = userUnitAssignmentRepository
                .findAllByUserIdAndTenantId(user.getId(), tenantId)
                .stream()
                .map(UserUnitAssignment::getUnit)
                .map(BaseEntity::getId)
                .toList();

        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(), user.getEmail(), tenantId,
                membership.getRole().name(), unitIds, false
        );

        String rawRefreshToken = jwtTokenProvider.generateRefreshToken();
        saveRefreshToken(rawRefreshToken, user.getId(), tenantId);

        return new AuthResponse(accessToken, rawRefreshToken,
                user.getId(), tenantId, membership.getRole().name());
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        String tokenHash = hashToken(request.refreshToken());

        RefreshToken storedToken = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new InvalidCredentialsException("Token de atualização inválido"));

        if (storedToken.isRevoked()) {
            // Apresentar um refresh token JÁ revogado (rotacionado) é o sinal clássico de roubo: o cliente
            // legítimo nunca reapresenta um token trocado. Pela BCP de rotação (OAuth 2.1), trata-se como
            // comprometimento — revoga toda a família de tokens do usuário, forçando novo login em todos os
            // dispositivos. (O branch da corrida em revokeIfActive abaixo é double-submit legítimo, não reuso.)
            log.warn("Reuso de refresh token revogado detectado para user {} — revogando todos os tokens da sessão",
                    storedToken.getUserId());
            refreshTokenRepository.revokeAllByUserId(storedToken.getUserId());
            throw new InvalidCredentialsException("Token de atualização foi revogado");
        }

        if (storedToken.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new InvalidCredentialsException("Token de atualização expirado");
        }

        // Revogação atômica (compare-and-swap): sob /refresh concorrente com o mesmo token, só uma
        // requisição atualiza 1 linha; as demais recebem 0 e são rejeitadas (sem rotação dupla).
        if (refreshTokenRepository.revokeIfActive(tokenHash) == 0) {
            throw new InvalidCredentialsException("Token de atualização foi revogado");
        }

        User user = userRepository.findById(storedToken.getUserId())
                .orElseThrow(() -> new EntityNotFoundException("Usuário não encontrado"));

        // Revalida no refresh: desativar o usuário (ou o tenant, em loginAsTenantUser) precisa surtir
        // efeito. Sem isto, como cada refresh rotaciona o token com TTL cheio, a sessão se renovaria
        // para sempre mesmo após a conta ser desativada.
        if (!user.isActive()) {
            throw new InvalidCredentialsException("Conta de usuário desativada");
        }

        if (storedToken.getTenantId() == null && user.isPlatformAdmin()) {
            return loginAsPlatformAdmin(user);
        }

        return loginAsTenantUser(user, storedToken.getTenantId());
    }

    /**
     * Logout escopado à sessão do tenant corrente: revoga apenas os refresh tokens do usuário
     * naquele tenant (ou os sem tenant, no caso do PLATFORM_ADMIN), preservando as sessões do
     * usuário em outros tenants/dispositivos.
     */
    @Transactional
    public void logout(UUID userId, UUID tenantId) {
        refreshTokenRepository.revokeAllByUserIdAndTenantId(userId, tenantId);
    }

    private void saveRefreshToken(String rawToken, UUID userId, UUID tenantId) {
        RefreshToken token = RefreshToken.builder()
                .userId(userId)
                .tenantId(tenantId)
                .tokenHash(hashToken(rawToken))
                .expiresAt(OffsetDateTime.now().plus(jwtConfig.getRefreshTokenExpiration(), ChronoUnit.MILLIS))
                .revoked(false)
                .build();
        refreshTokenRepository.save(token);
    }

    private String hashToken(String token) {
        try {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            byte[] hash = digest.digest(token.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(hash);
        } catch (NoSuchAlgorithmException e) {
            throw new RuntimeException("SHA-256 not available", e);
        }
    }
}
