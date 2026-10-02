package br.com.starprotecaoai.starprotecaoapi.ai.application;

/**
 * Chaves do {@code ToolContext} do Spring AI. O escopo congelado viaja no objeto {@code Prompt} (não em
 * ThreadLocal) e chega ao {@code ToolCallback.call(input, toolContext)} na thread do Reactor — é assim que
 * o RBAC/escopo sobrevive ao streaming SSE.
 */
public final class AiToolContextKeys {

    private AiToolContextKeys() {
    }

    /** {@code AiRequestScope} imutável, injetado na thread do request antes de abrir o stream. */
    public static final String SCOPE = "ai.request.scope";

    /** Contador mutável de rodadas de tool por turno (teto hard — o Spring AI 2.0 não tem max-iterations). */
    public static final String ROUNDS = "ai.tool.rounds";

    /**
     * {@link AiToolEventEmitter} — emissor dos eventos {@code tool}/{@code notice} para o SSE.
     * Ausente ⇒ a tool não emite nada (eval/testes/chamadas não-SSE).
     */
    public static final String EVENT_SINK = "ai.event.sink";
}
