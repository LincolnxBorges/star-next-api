package br.com.starprotecaoai.starprotecaoapi.auth.infrastructure;

import io.jsonwebtoken.*;
import io.jsonwebtoken.security.Keys;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import javax.crypto.SecretKey;
import java.nio.charset.StandardCharsets;
import java.util.*;

@Component
@RequiredArgsConstructor
public class JwtTokenProvider {

    private final JwtConfig jwtConfig;

    private SecretKey getSigningKey() {
        return Keys.hmacShaKeyFor(jwtConfig.getSecret().getBytes(StandardCharsets.UTF_8));
    }

    public String generateAccessToken(UUID userId, String email, UUID tenantId,
                                       String role, List<UUID> unitIds,
                                       boolean platformAdmin) {
        var builder = Jwts.builder()
                .subject(userId.toString())
                .claim("email", email)
                .claim("role", role)
                .claim("platform_admin", platformAdmin);

        if (tenantId != null) {
            builder.claim("tenant_id", tenantId.toString());
        }

        if (unitIds != null) {
            builder.claim("unit_ids", unitIds.stream().map(UUID::toString).toList());
        }

        return builder
                .issuedAt(new Date())
                .expiration(new Date(System.currentTimeMillis() + jwtConfig.getAccessTokenExpiration()))
                .signWith(getSigningKey())
                .compact();
    }

    public String generateRefreshToken() {
        return UUID.randomUUID().toString() + UUID.randomUUID().toString();
    }

    public Claims parseAccessToken(String token) {
        return Jwts.parser()
                .verifyWith(getSigningKey())
                .build()
                .parseSignedClaims(token)
                .getPayload();
    }

    public boolean isTokenValid(String token) {
        try {
            parseAccessToken(token);
            return true;
        } catch (JwtException | IllegalArgumentException e) {
            return false;
        }
    }

    public UUID extractUserId(Claims claims) {
        return UUID.fromString(claims.getSubject());
    }

    public UUID extractTenantId(Claims claims) {
        String tenantId = claims.get("tenant_id", String.class);
        return tenantId != null ? UUID.fromString(tenantId) : null;
    }

    public boolean extractPlatformAdmin(Claims claims) {
        Boolean value = claims.get("platform_admin", Boolean.class);
        return value != null && value;
    }

    public String extractRole(Claims claims) {
        return claims.get("role", String.class);
    }

    @SuppressWarnings("unchecked")
    public List<UUID> extractUnitIds(Claims claims) {
        List<String> ids = claims.get("unit_ids", List.class);
        if (ids == null) return List.of();
        return ids.stream().map(UUID::fromString).toList();
    }
}
