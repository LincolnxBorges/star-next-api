package br.com.starprotecaoai.starprotecaoapi.auth.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.auth.domain.entity.RefreshToken;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import java.util.Optional;
import java.util.UUID;

public interface RefreshTokenRepository extends JpaRepository<RefreshToken, UUID> {
    Optional<RefreshToken> findByTokenHash(String tokenHash);

    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.userId = :userId AND r.revoked = false")
    void revokeAllByUserId(UUID userId);

    /**
     * Revoga o token atomicamente apenas se ainda estiver ativo. O guard {@code revoked = false} na cláusula
     * WHERE garante que, entre requisições /refresh concorrentes com o mesmo token, só UMA atualize 1 linha —
     * as demais recebem 0 e devem ser rejeitadas (evita rotação/reuso concorrente do mesmo refresh token).
     */
    @Modifying
    @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.tokenHash = :tokenHash AND r.revoked = false")
    int revokeIfActive(String tokenHash);
}
