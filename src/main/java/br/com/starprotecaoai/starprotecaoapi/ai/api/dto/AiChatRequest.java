package br.com.starprotecaoai.starprotecaoapi.ai.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo de uma mensagem de chat. Conversa efêmera na v1 (histórico só em memória, com TTL — nada persistido).
 * O {@code @Size} é um dos limites de entrada que, junto com o teto de rodadas de tool e a quota por tenant,
 * fecham o vetor de custo/DoS.
 *
 * @param message        a mensagem do usuário
 * @param conversationId id opaco da conversa (o cliente gera e reenvia) para continuidade multi-turn efêmera;
 *                       ausente ⇒ single-turn sem histórico. Namespaced por tenant+usuário no servidor.
 */
public record AiChatRequest(
        @NotBlank(message = "message é obrigatório")
        @Size(max = 2000, message = "message não pode exceder 2000 caracteres")
        String message,

        @Size(max = 64, message = "conversationId não pode exceder 64 caracteres")
        String conversationId
) {
}
