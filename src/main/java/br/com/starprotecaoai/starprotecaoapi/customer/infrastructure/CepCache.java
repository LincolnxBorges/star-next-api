package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;

import java.time.Duration;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * Cache de CEP → endereço, em memória e limitado.
 *
 * <h2>Por que existe</h2>
 * Enquanto o autopreenchimento era feito pelo browser, quem chamava a ViaCep era o visitante, de
 * milhares de IPs. Com o endpoint público, quem chama somos <b>nós</b>, de duas máquinas — e se a
 * ViaCep bloquear nosso IP de saída, o CEP cai para <b>todos os tenants ao mesmo tempo</b>. O cache é
 * o que mantém o volume externo baixo o suficiente para isso não acontecer.
 *
 * <h2>Resultado negativo também é cacheado — é a metade que mais importa</h2>
 * O abuso previsível não é pedir o mesmo CEP mil vezes: é <b>varrer</b> números de 8 dígitos, e a
 * imensa maioria não existe. Cachear só os acertos deixaria justamente o caminho do atacante batendo
 * na ViaCep a cada requisição. {@link Entry#value()} nulo é o marcador de "não existe".
 *
 * <h2>Limite de tamanho não é otimização</h2>
 * A chave é controlada por quem chama e o espaço tem 100 milhões de valores. Sem teto, a mesma
 * varredura vira consumo de heap. LRU com {@code removeEldestEntry} descarta o menos usado ao encher.
 *
 * <p>TTL longo porque a base dos Correios muda em escala de meses; o que se perde ao cachear por um
 * dia é um logradouro novo demorar até 24h para autopreencher — irrelevante perto de derrubar a
 * integração para todo mundo.
 */
class CepCache {

    /** {@code value == null} significa "a ViaCep respondeu que este CEP não existe". */
    private record Entry(CepResponse value, long expiresAtNanos) {}

    private final int maxEntries;
    private final long ttlNanos;
    private final Map<String, Entry> entries;

    CepCache(int maxEntries, Duration ttl) {
        this.maxEntries = maxEntries;
        this.ttlNanos = ttl.toNanos();
        // accessOrder = true → LRU de verdade (a leitura conta como uso), não FIFO de inserção.
        this.entries = new LinkedHashMap<>(16, 0.75f, true) {
            @Override
            protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
                return size() > CepCache.this.maxEntries;
            }
        };
    }

    /**
     * @return {@code Optional.empty()} = não sei, vá à ViaCep. {@code Optional.of(Optional.empty())} =
     *         sei que <b>não existe</b>. {@code Optional.of(Optional.of(cep))} = sei o endereço.
     *         O duplo Optional é o preço de distinguir "sem resposta" de "resposta negativa" — colapsar
     *         os dois faria a varredura de CEPs inexistentes furar o cache.
     */
    synchronized Optional<Optional<CepResponse>> get(String cep) {
        Entry entry = entries.get(cep);
        if (entry == null) {
            return Optional.empty();
        }
        if (System.nanoTime() - entry.expiresAtNanos() >= 0) {
            entries.remove(cep);
            return Optional.empty();
        }
        return Optional.of(Optional.ofNullable(entry.value()));
    }

    synchronized void putFound(String cep, CepResponse value) {
        entries.put(cep, new Entry(value, System.nanoTime() + ttlNanos));
    }

    synchronized void putNotFound(String cep) {
        entries.put(cep, new Entry(null, System.nanoTime() + ttlNanos));
    }

    /** Visível para teste. */
    synchronized int size() {
        return entries.size();
    }
}
