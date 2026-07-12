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
     * Responde à mensagem do usuário em streaming (token a token), executando tools do catálogo sob o escopo
     * congelado. Só o texto narrado sai por aqui; os dados estruturados das tools vão no payload auditado.
     *
     * @param conversationId id opaco da conversa (do cliente) para continuidade multi-turn efêmera;
     *                       {@code null}/vazio ⇒ single-turn sem histórico.
     */
    Flux<String> stream(AiRequestScope scope, String conversationId, String userMessage);
}
