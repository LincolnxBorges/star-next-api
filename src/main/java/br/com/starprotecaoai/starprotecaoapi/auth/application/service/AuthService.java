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
import br.com.starprotecaoai.starprotecaoapi.membership.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.membership.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.membership.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.membership.domain.repository.UserUnitAssignmentRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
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
@RequiredArgsConstructor
public class AuthService {

    private final UserRepository userRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final UserUnitAssignmentRepository userUnitAssignmentRepository;
    private final RefreshTokenRepository refreshTokenRepository;
    private final JwtTokenProvider jwtTokenProvider;
    private final JwtConfig jwtConfig;
    private final PasswordEncoder passwordEncoder;

    @Transactional
    public AuthResponse login(LoginRequest request) {
        User user = userRepository.findByEmail(request.email())
                .orElseThrow(() -> new IllegalArgumentException("Invalid email or password"));

        if (!user.isActive()) {
            throw new IllegalArgumentException("User account is disabled");
        }

        if (!passwordEncoder.matches(request.password(), user.getPasswordHash())) {
            throw new IllegalArgumentException("Invalid email or password");
        }

        UserTenantRole membership = userTenantRoleRepository
                .findByUserIdAndTenantId(user.getId(), request.tenantId())
                .orElseThrow(() -> new IllegalArgumentException("User is not a member of this tenant"));

        if (!membership.isActive()) {
            throw new IllegalArgumentException("User membership is disabled for this tenant");
        }

        var unitIds = userUnitAssignmentRepository
                .findAllByUserIdAndTenantId(user.getId(), request.tenantId())
                .stream()
                .map(UserUnitAssignment::getUnit)
                .map(unit -> unit.getId())
                .toList();

        String accessToken = jwtTokenProvider.generateAccessToken(
                user.getId(), user.getEmail(), request.tenantId(),
                membership.getRole().name(), unitIds
        );

        String rawRefreshToken = jwtTokenProvider.generateRefreshToken();
        saveRefreshToken(rawRefreshToken, user.getId(), request.tenantId());

        return new AuthResponse(
                accessToken, rawRefreshToken,
                user.getId(), request.tenantId(),
                membership.getRole().name()
        );
    }

    @Transactional
    public AuthResponse refresh(RefreshTokenRequest request) {
        String tokenHash = hashToken(request.refreshToken());

        RefreshToken storedToken = refreshTokenRepository.findByTokenHash(tokenHash)
                .orElseThrow(() -> new IllegalArgumentException("Invalid refresh token"));

        if (storedToken.isRevoked()) {
            throw new IllegalArgumentException("Refresh token has been revoked");
        }

        if (storedToken.getExpiresAt().isBefore(OffsetDateTime.now())) {
            throw new IllegalArgumentException("Refresh token has expired");
        }

        // Revoke old token (rotation)
        storedToken.setRevoked(true);
        refreshTokenRepository.save(storedToken);

        User user = userRepository.findById(storedToken.getUserId())
                .orElseThrow(() -> new EntityNotFoundException("User not found"));

        UserTenantRole membership = userTenantRoleRepository
                .findByUserIdAndTenantId(user.getId(), storedToken.getTenantId())
                .orElseThrow(() -> new IllegalArgumentException("User is no longer a member of this tenant"));

        var unitIds = userUnitAssignmentRepository
                .findAllByUserIdAndTenantId(user.getId(), storedToken.getTenantId())
                .stream()
                .map(UserUnitAssignment::getUnit)
                .map(unit -> unit.getId())
                .toList();

        String newAccessToken = jwtTokenProvider.generateAccessToken(
                user.getId(), user.getEmail(), storedToken.getTenantId(),
                membership.getRole().name(), unitIds
        );

        String newRawRefreshToken = jwtTokenProvider.generateRefreshToken();
        saveRefreshToken(newRawRefreshToken, user.getId(), storedToken.getTenantId());

        return new AuthResponse(
                newAccessToken, newRawRefreshToken,
                user.getId(), storedToken.getTenantId(),
                membership.getRole().name()
        );
    }

    @Transactional
    public void logout(UUID userId) {
        refreshTokenRepository.revokeAllByUserId(userId);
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
