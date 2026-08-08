package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/** Cobre os dois comportamentos não óbvios do limiter: reenchimento e degradação sob pressão de memória. */
class InMemoryRateLimiterTest {

    private InMemoryRateLimiter limiter;

    @BeforeEach
    void setUp() {
        limiter = new InMemoryRateLimiter();
        ReflectionTestUtils.setField(limiter, "maxKeys", 100_000);
        ReflectionTestUtils.setField(limiter, "idleEviction", Duration.ofHours(1));
    }

    @Test
    void allowsUpToCapacityThenReportsRetryAfter() {
        var limit = new InMemoryRateLimiter.Limit(3, Duration.ofMinutes(10));

        assertThat(limiter.acquire("k", limit)).isZero();
        assertThat(limiter.acquire("k", limit)).isZero();
        assertThat(limiter.acquire("k", limit)).isZero();

        long retryAfter = limiter.acquire("k", limit);
        assertThat(retryAfter).isPositive();
        // Reenchimento contínuo: 3 tokens por 10min ⇒ ~200s por token. Retry-After nunca é 0, senão o
        // cliente repetiria no mesmo instante.
        assertThat(retryAfter).isBetween(1L, 200L);
    }

    /** Balde reenche com o tempo — janela curta libera na sequência. */
    @Test
    void refillsOverTime() throws InterruptedException {
        var limit = new InMemoryRateLimiter.Limit(1, Duration.ofMillis(50));

        assertThat(limiter.acquire("k", limit)).isZero();
        assertThat(limiter.acquire("k", limit)).isPositive();

        Thread.sleep(80);
        assertThat(limiter.acquire("k", limit)).isZero();
    }

    /**
     * Chaves distintas não se contaminam — é o que faz um IP barrado não derrubar o visitante seguinte.
     */
    @Test
    void keysAreIndependent() {
        var limit = new InMemoryRateLimiter.Limit(1, Duration.ofMinutes(10));

        assertThat(limiter.acquire("a", limit)).isZero();
        assertThat(limiter.acquire("a", limit)).isPositive();
        assertThat(limiter.acquire("b", limit)).isZero();
    }

    /**
     * O IP entra na chave e é atacante-controlado quando o {@code X-Forwarded-For} é forjado. Ao bater
     * o teto de chaves, o excedente <b>não</b> vira ilimitado: cai num balde compartilhado, degradando
     * para um teto global. Fail-closed — liberar sob pressão de memória é exatamente o que o ataque quer.
     */
    @Test
    void overflowDegradesToSharedBucketInsteadOfUnlimitedKeys() {
        ReflectionTestUtils.setField(limiter, "maxKeys", 2);
        var limit = new InMemoryRateLimiter.Limit(1, Duration.ofMinutes(10));

        assertThat(limiter.acquire("ip:1", limit)).isZero();
        assertThat(limiter.acquire("ip:2", limit)).isZero();

        // A partir daqui todo IP novo compartilha o mesmo balde: o primeiro passa, o resto é barrado.
        assertThat(limiter.acquire("ip:3", limit)).isZero();
        assertThat(limiter.acquire("ip:4", limit)).isPositive();
        assertThat(limiter.acquire("ip:5", limit)).isPositive();

        // E o mapa para de crescer: 2 chaves reais + 1 balde de overflow.
        assertThat(limiter.size()).isEqualTo(3);
    }

    @Test
    void evictionDropsIdleBuckets() {
        ReflectionTestUtils.setField(limiter, "idleEviction", Duration.ZERO);
        limiter.acquire("k", new InMemoryRateLimiter.Limit(1, Duration.ofMinutes(10)));
        assertThat(limiter.size()).isEqualTo(1);

        limiter.evictIdleBuckets();

        assertThat(limiter.size()).isZero();
    }
}
