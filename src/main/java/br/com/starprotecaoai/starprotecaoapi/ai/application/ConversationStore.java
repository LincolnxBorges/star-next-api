package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Deque;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Histórico de conversa EFÊMERO (v1): apenas em memória, com TTL e teto de tamanho — nada é persistido, o
 * que evita a superfície LGPD de guardar transcritos. Multi-turn dura enquanto a conversa está ativa; some no
 * restart. A pergunta de "retenção exata" fica para uma fase futura (persistir ChatConversation/ChatMessage).
 *
 * <p><b>Chave de escopo COMPLETA</b> ({@code tenantId + userId + conversationId}): uma chave incompleta
 * vazaria mensagens entre usuários/tenants de forma intermitente e invisível em teste de 1 usuário. O
 * {@code conversationId} é opaco, escolhido pelo cliente; namespaced por tenant+usuário no servidor, ele
 * nunca colide entre pessoas. Sem {@code conversationId} ⇒ sem histórico (single-turn, comportamento antigo).
 *
 * <p>Bounded por construção: LRU (evita crescer sem limite no heap de 256MB) + TTL (conversa parada expira) +
 * teto de turnos por conversa (controla o custo de tokens do contexto). Acesso serializado por um lock único
 * — suficiente para o volume de chat; nada de contenção quente aqui.
 */
@Component
public class ConversationStore {

    public enum Role { USER, ASSISTANT }

    /** Um turno da conversa (papel + texto narrado). Só texto — dados estruturados de tool não entram aqui. */
    public record Turn(Role role, String content) {
    }

    @Value("${app.ai.history.max-conversations:2000}")
    private int maxConversations;

    /** Teto de turnos guardados por conversa (mantém os mais recentes). Ex.: 20 = ~10 idas e voltas. */
    @Value("${app.ai.history.max-turns-per-conversation:20}")
    private int maxTurnsPerConversation;

    @Value("${app.ai.history.ttl:PT30M}")
    private Duration ttl;

    private final Map<String, Entry> store = new LinkedHashMap<>(16, 0.75f, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Entry> eldest) {
            return size() > maxConversations; // LRU: descarta a conversa mais antiga por acesso
        }
    };

    /** Turnos anteriores da conversa (vazio se não há conversationId, se expirou ou se é nova). */
    public List<Turn> history(AiRequestScope scope, String conversationId) {
        String key = keyOrNull(scope, conversationId);
        if (key == null) {
            return List.of();
        }
        synchronized (store) {
            Entry entry = store.get(key);
            if (entry == null) {
                return List.of();
            }
            if (isExpired(entry)) {
                store.remove(key);
                return List.of();
            }
            return new ArrayList<>(entry.turns);
        }
    }

    /** Anexa o par (usuário, assistente) ao fim da conversa. No-op sem conversationId ou resposta vazia. */
    public void append(AiRequestScope scope, String conversationId, String userMessage, String assistantMessage) {
        String key = keyOrNull(scope, conversationId);
        if (key == null || assistantMessage == null || assistantMessage.isBlank()) {
            return; // só guarda pares completos; turno sem narração não vira contexto
        }
        synchronized (store) {
            Entry entry = store.get(key);
            if (entry == null || isExpired(entry)) {
                entry = new Entry();
                store.put(key, entry);
            }
            entry.lastTouchedMs = now();
            entry.turns.addLast(new Turn(Role.USER, userMessage));
            entry.turns.addLast(new Turn(Role.ASSISTANT, assistantMessage));
            while (entry.turns.size() > maxTurnsPerConversation) {
                entry.turns.removeFirst(); // descarta os turnos mais antigos, mantém o custo de contexto limitado
            }
        }
    }

    private boolean isExpired(Entry entry) {
        return now() - entry.lastTouchedMs > ttl.toMillis();
    }

    /** tenantId:userId:conversationId — chave completa. null quando não há conversationId (sem histórico). */
    private static String keyOrNull(AiRequestScope scope, String conversationId) {
        if (conversationId == null || conversationId.isBlank()) {
            return null;
        }
        return scope.tenantId() + ":" + scope.userId() + ":" + conversationId.trim();
    }

    private static long now() {
        return System.currentTimeMillis();
    }

    private static final class Entry {
        long lastTouchedMs = now();
        final Deque<Turn> turns = new ArrayDeque<>();
    }
}
