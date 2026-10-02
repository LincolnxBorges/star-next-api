package br.com.starprotecaoai.starprotecaoapi.ai.application;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Canal por onde o {@link GatewayToolCallback} empurra eventos para o stream SSE: o payload estruturado de uma
 * tool bem-sucedida ({@code tool}) e os avisos de banner ({@code notice}). Vive no {@code ToolContext} (chave {@link AiToolContextKeys#EVENT_SINK}) — interface dedicada em
 * vez de {@code Consumer} cru para o {@code instanceof} do callback ser inequívoco.
 *
 * <p>A implementação de produção escreve num {@code Sinks.Many} do runtime (thread-safe; a escrita no
 * {@code SseEmitter} sai serializada pelo {@code Flux.merge}). <b>Ausência do emitter é no-op</b>: eval
 * harness, testes e qualquer chamada não-SSE seguem funcionando sem emitir nada.
 */
@FunctionalInterface
public interface AiToolEventEmitter {

    void emit(AiSseEvent event);

    /**
     * Embrulha um emissor de UM turno para deixar passar cada {@code notice} no máximo uma vez: se o modelo tenta
     * três tools e as três batem na quota, o front recebe um banner, não três. Eventos {@code tool} passam todos.
     * Thread-safe — as tools rodam no executor do gateway.
     */
    static AiToolEventEmitter dedupingNotices(AiToolEventEmitter delegate) {
        Set<AiSseEvent.NoticeCode> sent = ConcurrentHashMap.newKeySet();
        return event -> {
            if (event instanceof AiSseEvent.Notice notice && !sent.add(notice.code())) {
                return;
            }
            delegate.emit(event);
        };
    }
}
