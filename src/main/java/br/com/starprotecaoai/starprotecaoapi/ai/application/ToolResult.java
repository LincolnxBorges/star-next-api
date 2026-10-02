package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;

/**
 * Resultado de uma passagem pelo gateway. É o que a ponte com o {@code ChatClient} (leva do SSE)
 * entregará ao modelo: em SUCCESS, o {@code payloadJson} escopado; em DENIED/ERROR, uma {@code message}
 * curta e genérica que o modelo narra — nunca stacktrace nem detalhe interno. {@code notice} (opcional) pede
 * que a recusa também vire banner no front ({@code event: notice}); {@code null} = só narração.
 */
public record ToolResult(
        String toolName,
        AiInvocationOutcome outcome,
        String payloadJson,
        String message,
        AiSseEvent.NoticeCode notice
) {
    public static ToolResult success(String toolName, String payloadJson) {
        return new ToolResult(toolName, AiInvocationOutcome.SUCCESS, payloadJson, null, null);
    }

    public static ToolResult denied(String toolName, String message) {
        return denied(toolName, message, null);
    }

    public static ToolResult denied(String toolName, String message, AiSseEvent.NoticeCode notice) {
        return new ToolResult(toolName, AiInvocationOutcome.DENIED, null, message, notice);
    }

    public static ToolResult error(String toolName, String message) {
        return new ToolResult(toolName, AiInvocationOutcome.ERROR, null, message, null);
    }

    public boolean isSuccess() {
        return outcome == AiInvocationOutcome.SUCCESS;
    }
}
