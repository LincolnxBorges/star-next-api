package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Rate limiter de token bucket <b>em memória, por instância</b>.
 *
 * <h2>Por que em memória, e o que isso custa</h2>
 * Não existe Redis nem abstração de cache no projeto, e produção roda {@code min_machines_running = 2}
 * ({@code fly.toml}). Consequência aceita conscientemente: cada máquina tem o seu balde, o balanceador
 * decide qual você acerta, e <b>o limite efetivo é o dobro do configurado</b>. Por isso toda chave de
 * configuração que usa este limiter deve trazer o número <b>já dividido por 2</b> — quem calibrar
 * depois não vai lembrar do fator, então ele está escrito no {@code application.properties}.
 *
 * <p>As alternativas foram descartadas no design: contador no Postgres é uma escrita por requisição
 * num endpoint público (vira o próprio vetor de carga); Redis é infra e custo novos; rate limit na
 * borda não conhece tenant nem unidade, perdendo o segundo eixo.
 *
 * <h2>Token bucket, não janela fixa</h2>
 * Janela fixa permite 2× a cota na virada da janela — somado ao 2× das duas máquinas daria 4×, o que
 * tornaria o número configurado ficção. O balde reenche continuamente e não tem borda.
 *
 * <h2>Contenção de memória</h2>
 * A chave inclui o IP do cliente, que num endpoint anônimo é atacante-controlado (ver a ressalva sobre
 * {@code X-Forwarded-For} em {@link PublicRateLimitFilter}). Sem teto, encher o mapa com IPs únicos
 * derruba a JVM. Ao bater {@code maxKeys}, chaves novas <b>não</b> passam a ser ilimitadas: elas caem
 * num balde compartilhado por limite — o ataque degrada para um teto global em vez de furar o limiter.
 */
@Component
@Slf4j
public class InMemoryRateLimiter {

    /**
     * @param capacity número de requisições permitidas por {@code window}. <b>Já dividido por 2</b> nas
     *                 chaves de configuração, por causa das duas máquinas.
     * @param window   tempo de reenchimento completo do balde.
     */
    public record Limit(int capacity, Duration window) {
        public Limit {
            if (capacity <= 0 || window == null || window.isZero() || window.isNegative()) {
                throw new IllegalArgumentException("capacity > 0 e window > 0 são obrigatórios");
            }
        }
    }

    /** Teto de chaves distintas em memória, antes de o excedente cair no balde compartilhado. */
    @Value("${app.public-funnel.rate-limit.max-keys:100000}")
    private int maxKeys = 100_000;

    /** Baldes parados por mais tempo que isto são descartados na varredura. */
    @Value("${app.public-funnel.rate-limit.idle-eviction:PT1H}")
    private Duration idleEviction = Duration.ofHours(1);

    private final Map<String, Bucket> buckets = new ConcurrentHashMap<>();

    /**
     * Consome um token da chave.
     *
     * @return {@code 0} se permitido; caso contrário, os segundos a esperar (valor do
     *         {@code Retry-After}), sempre {@code >= 1}.
     */
    public long acquire(String key, Limit limit) {
        String effectiveKey = buckets.size() >= maxKeys && !buckets.containsKey(key)
                // Degradação sob pressão de memória: excedente compartilha um balde por limite em vez
                // de criar chave nova. Fail-CLOSED de propósito — este é um guarda de custo e de abuso,
                // e liberar sob pressão seria exatamente o que o atacante quer.
                ? "overflow:" + limit.capacity() + ":" + limit.window()
                : key;

        Bucket bucket = buckets.computeIfAbsent(effectiveKey, k -> new Bucket(limit.capacity()));
        return bucket.tryConsume(limit, System.nanoTime());
    }

    /**
     * Descarta baldes ociosos. Sem isto o mapa só cresce: cada IP visto uma única vez ficaria residente
     * para sempre.
     */
    @Scheduled(fixedDelayString = "${app.public-funnel.rate-limit.eviction-interval-ms:600000}")
    void evictIdleBuckets() {
        long cutoffNanos = System.nanoTime() - idleEviction.toNanos();
        int before = buckets.size();
        buckets.entrySet().removeIf(e -> e.getValue().isIdleSince(cutoffNanos));
        int removed = before - buckets.size();
        if (removed > 0) {
            log.debug("Rate limiter: {} baldes ociosos descartados, {} residentes", removed, buckets.size());
        }
    }

    /** Visível para teste: número de chaves residentes. */
    int size() {
        return buckets.size();
    }

    /**
     * Balde de tokens de uma chave. {@code synchronized} em vez de CAS porque a seção crítica é de
     * dezenas de nanossegundos e a contenção real é por chave (um IP, uma unidade), não global.
     */
    private static final class Bucket {
        private double tokens;
        private long lastRefillNanos;

        private Bucket(int capacity) {
            this.tokens = capacity;
            this.lastRefillNanos = System.nanoTime();
        }

        private synchronized long tryConsume(Limit limit, long nowNanos) {
            double tokensPerNano = (double) limit.capacity() / limit.window().toNanos();
            long elapsed = Math.max(0, nowNanos - lastRefillNanos);
            tokens = Math.min(limit.capacity(), tokens + elapsed * tokensPerNano);
            lastRefillNanos = nowNanos;

            if (tokens >= 1.0d) {
                tokens -= 1.0d;
                return 0L;
            }
            long waitNanos = (long) Math.ceil((1.0d - tokens) / tokensPerNano);
            // Arredonda para cima: Retry-After de 0 convidaria o cliente a repetir imediatamente.
            return Math.max(1L, (waitNanos + 999_999_999L) / 1_000_000_000L);
        }

        private synchronized boolean isIdleSince(long cutoffNanos) {
            return lastRefillNanos - cutoffNanos < 0;
        }
    }
}
