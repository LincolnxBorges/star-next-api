package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.auth.domain.entity.RefreshToken;
import br.com.starprotecaoai.starprotecaoapi.auth.domain.repository.RefreshTokenRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o revoke atômico do refresh token (follow-up de concorrência do Fix #4): revokeIfActive só
 * atualiza a linha se ela ainda estiver ativa, então entre /refresh concorrentes com o mesmo token
 * apenas o primeiro consegue (retorna 1) e o segundo é rejeitado (retorna 0).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class RefreshTokenRotationTest {

    @Autowired
    private RefreshTokenRepository refreshTokenRepository;

    // IDs do seed (V7/V9) — satisfazem as FKs user_id/tenant_id de refresh_tokens.
    private static final UUID SEED_USER = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final UUID SEED_TENANT = UUID.fromString("b0000000-0000-0000-0000-000000000001");

    @Test
    void revokeIfActive_succeedsOnce_thenReturnsZero() {
        String hash = "hash-" + UUID.randomUUID();
        refreshTokenRepository.saveAndFlush(RefreshToken.builder()
                .userId(SEED_USER)
                .tenantId(SEED_TENANT)
                .tokenHash(hash)
                .expiresAt(OffsetDateTime.now().plusDays(7))
                .revoked(false)
                .build());

        // primeira rotação vence...
        assertThat(refreshTokenRepository.revokeIfActive(hash)).isEqualTo(1);
        // ...uma segunda tentativa (rotação concorrente / replay) não atualiza nada
        assertThat(refreshTokenRepository.revokeIfActive(hash)).isEqualTo(0);
    }
}
