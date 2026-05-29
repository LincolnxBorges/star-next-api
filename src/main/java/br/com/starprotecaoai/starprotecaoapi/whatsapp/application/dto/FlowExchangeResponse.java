package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto;

import com.fasterxml.jackson.annotation.JsonInclude;

import java.util.Map;

/**
 * Payload de resposta que será cifrado e devolvido à Meta no exchange endpoint.
 *
 * - Ping:    screen = null,      data = {status: active}
 * - Tela:    screen = SCREEN_ID, data = {campos para a próxima tela}
 * - Erro:    screen = atual,     data = {error_message: "..."}
 */
@JsonInclude(JsonInclude.Include.NON_NULL)
public record FlowExchangeResponse(String screen, Map<String, Object> data) {

    public static FlowExchangeResponse ping() {
        return new FlowExchangeResponse(null, Map.of("status", "active"));
    }

    public static FlowExchangeResponse navigateTo(String screen, Map<String, Object> data) {
        return new FlowExchangeResponse(screen, data);
    }

    /** Permanece na mesma tela exibindo uma mensagem de erro ao usuário. */
    public static FlowExchangeResponse stayWithError(String currentScreen, String errorMessage) {
        return new FlowExchangeResponse(currentScreen, Map.of("error_message", errorMessage));
    }
}
