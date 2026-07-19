package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import reactor.core.publisher.Flux;

/**
 * Costura do provider de IA — o resto do módulo depende desta interface, não do Spring AI. Se o framework
 * tropeçar, o plano B (loop direto na API do Claude) implementa a mesma interface e o catálogo/gateway/tools
 * sobrevivem 100%. O escopo é passado explícito e viaja às tools via {@code ToolContext} (nunca ThreadLocal).
 */
public interface AssistantRuntime {

    /**
     * Responde à mensagem do usuário em streaming, executando tools do catálogo sob o escopo congelado.
     * O stream é tipado: {@code Token} (narração, chunk a chunk), {@code Tool} (payload estruturado de cada
     * tool bem-sucedida, na ordem em que foi chamada) e um {@code Done} final. Ver {@link AiSseEvent}.
     *
     * @param conversationId id opaco da conversa (do cliente) para continuidade multi-turn efêmera;
     *                       {@code null}/vazio ⇒ single-turn sem histórico.
     */
    Flux<AiSseEvent> stream(AiRequestScope scope, String conversationId, String userMessage);
}
