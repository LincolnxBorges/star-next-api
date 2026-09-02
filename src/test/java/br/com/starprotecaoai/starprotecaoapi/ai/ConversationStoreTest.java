package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.ConversationStore;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Histórico efêmero: guarda pares (usuário, assistente) por conversationId; isola por escopo; respeita
 * TTL e teto de turnos; sem conversationId não guarda nada (single-turn).
 */
class ConversationStoreTest {

    private ConversationStore store(Duration ttl, int maxTurns) {
        ConversationStore s = new ConversationStore();
        ReflectionTestUtils.setField(s, "maxConversations", 100);
        ReflectionTestUtils.setField(s, "maxTurnsPerConversation", maxTurns);
        ReflectionTestUtils.setField(s, "ttl", ttl);
        return s;
    }

    private AiRequestScope scope(UUID tenant, UUID user) {
        return new AiRequestScope(tenant, UUID.randomUUID(), ScopeKind.UNIT, user, "MANAGER", null);
    }

    @Test
    void guardaEDevolveOsTurnos() {
        ConversationStore store = store(Duration.ofMinutes(30), 20);
        AiRequestScope scope = scope(UUID.randomUUID(), UUID.randomUUID());

        store.append(scope, "c1", "quantas cotações?", "Você tem 5 cotações.");
        var history = store.history(scope, "c1");

        assertThat(history).hasSize(2);
        assertThat(history.get(0).role()).isEqualTo(ConversationStore.Role.USER);
        assertThat(history.get(0).content()).isEqualTo("quantas cotações?");
        assertThat(history.get(1).role()).isEqualTo(ConversationStore.Role.ASSISTANT);
    }

    @Test
    void semConversationIdNaoGuardaNada() {
        ConversationStore store = store(Duration.ofMinutes(30), 20);
        AiRequestScope scope = scope(UUID.randomUUID(), UUID.randomUUID());

        store.append(scope, null, "oi", "olá");
        store.append(scope, "  ", "oi", "olá");

        assertThat(store.history(scope, null)).isEmpty();
        assertThat(store.history(scope, "  ")).isEmpty();
    }

    @Test
    void naoGuardaRespostaVazia() {
        ConversationStore store = store(Duration.ofMinutes(30), 20);
        AiRequestScope scope = scope(UUID.randomUUID(), UUID.randomUUID());

        store.append(scope, "c1", "oi", "   "); // narração vazia → não vira contexto

        assertThat(store.history(scope, "c1")).isEmpty();
    }

    @Test
    void isolaPorUsuarioMesmoConversationId() {
        ConversationStore store = store(Duration.ofMinutes(30), 20);
        UUID tenant = UUID.randomUUID();
        AiRequestScope ana = scope(tenant, UUID.randomUUID());
        AiRequestScope bia = scope(tenant, UUID.randomUUID());

        store.append(ana, "c1", "segredo da Ana", "resposta pra Ana");

        // Bia usa o MESMO conversationId "c1" — não pode enxergar a conversa da Ana.
        assertThat(store.history(bia, "c1")).isEmpty();
        assertThat(store.history(ana, "c1")).hasSize(2);
    }

    @Test
    void expiraPorTtl() {
        ConversationStore store = store(Duration.ofMillis(1), 20);
        AiRequestScope scope = scope(UUID.randomUUID(), UUID.randomUUID());

        store.append(scope, "c1", "oi", "olá");
        // TTL de 1ms: aguarda passar e a próxima leitura deve considerar expirado.
        await(3);

        assertThat(store.history(scope, "c1")).isEmpty();
    }

    @Test
    void limitaTurnosAoTeto() {
        ConversationStore store = store(Duration.ofMinutes(30), 2); // teto = 2 turnos (1 par)
        AiRequestScope scope = scope(UUID.randomUUID(), UUID.randomUUID());

        store.append(scope, "c1", "pergunta 1", "resposta 1");
        store.append(scope, "c1", "pergunta 2", "resposta 2"); // deve empurrar o par antigo para fora

        var history = store.history(scope, "c1");
        assertThat(history).hasSize(2);
        assertThat(history.get(0).content()).isEqualTo("pergunta 2");
        assertThat(history.get(1).content()).isEqualTo("resposta 2");
    }

    private static void await(long ms) {
        try {
            Thread.sleep(ms);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
        }
    }
}
