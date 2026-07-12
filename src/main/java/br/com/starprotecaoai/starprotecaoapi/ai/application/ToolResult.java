package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;

/**
 * Resultado de uma passagem pelo gateway. É o que a ponte com o {@code ChatClient} (leva do SSE)
 * entregará ao modelo: em SUCCESS, o {@code payloadJson} escopado; em DENIED/ERROR, uma {@code message}
 * curta e genérica que o modelo narra — nunca stacktrace nem detalhe interno.
 */
public record ToolResult(
        String toolName,
        AiInvocationOutcome outcome,
        String payloadJson,
        String message
) {
    public static ToolResult success(String toolName, String payloadJson) {
        return new ToolResult(toolName, AiInvocationOutcome.SUCCESS, payloadJson, null);
    }

    public static ToolResult denied(String toolName, String message) {
        return new ToolResult(toolName, AiInvocationOutcome.DENIED, null, message);
    }

    public static ToolResult error(String toolName, String message) {
        return new ToolResult(toolName, AiInvocationOutcome.ERROR, null, message);
    }

    public boolean isSuccess() {
        return outcome == AiInvocationOutcome.SUCCESS;
    }
}
