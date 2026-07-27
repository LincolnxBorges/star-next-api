package br.com.starprotecaoai.starprotecaoapi.ai.application;

/**
 * Canal por onde o {@link GatewayToolCallback} empurra o payload estruturado de uma tool bem-sucedida para o
 * stream SSE. Vive no {@code ToolContext} (chave {@link AiToolContextKeys#EVENT_SINK}) — interface dedicada em
 * vez de {@code Consumer} cru para o {@code instanceof} do callback ser inequívoco.
 *
 * <p>A implementação de produção escreve num {@code Sinks.Many} do runtime (thread-safe; a escrita no
 * {@code SseEmitter} sai serializada pelo {@code Flux.merge}). <b>Ausência do emitter é no-op</b>: eval
 * harness, testes e qualquer chamada não-SSE seguem funcionando sem emitir nada.
 */
@FunctionalInterface
public interface AiToolEventEmitter {

    void emit(AiSseEvent.Tool event);
}
