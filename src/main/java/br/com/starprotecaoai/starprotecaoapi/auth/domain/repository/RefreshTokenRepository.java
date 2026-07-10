package br.com.starprotecaoai.starprotecaoapi.auth.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.auth.domain.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.userId = :userId AND r.revoked = false")
    void revokeAllByUserId(UUID userId);

    /**
     * Revoga os refresh tokens do usuário apenas no tenant informado (logout escopado à sessão).
     * Trata {@code tenantId} nulo (sessão de PLATFORM_ADMIN, sem tenant) sem casar com sessões de
     * outros tenants — a igualdade com NULL em SQL nunca é verdadeira, daí o ramo explícito.
     */
    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.userId = :userId AND r.revoked = false "
            + "AND (r.tenantId = :tenantId OR (:tenantId IS NULL AND r.tenantId IS NULL))")
    void revokeAllByUserIdAndTenantId(@Param("userId") UUID userId, @Param("tenantId") UUID tenantId);

    /**
     * Remove tokens já expirados (housekeeping). Só expirados — tokens revogados mas ainda dentro do
     * TTL permanecem para a detecção de reuso do /refresh, e serão removidos quando expirarem.
     */
    @Modifying
    @Query("DELETE FROM RefreshToken r WHERE r.expiresAt < :cutoff")
    int deleteAllByExpiresAtBefore(@Param("cutoff") OffsetDateTime cutoff);

    /**
     * Revoga o token atomicamente apenas se ainda estiver ativo. O guard {@code revoked = false} na cláusula
     * WHERE garante que, entre requisições /refresh concorrentes com o mesmo token, só UMA atualize 1 linha —
     * as demais recebem 0 e devem ser rejeitadas (evita rotação/reuso concorrente do mesmo refresh token).
     */
    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.tokenHash = :tokenHash AND r.revoked = false")
    int revokeIfActive(String tokenHash);
}
