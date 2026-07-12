package br.com.starprotecaoai.starprotecaoapi.ai.api.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Size;

/**
 * Corpo de uma mensagem de chat. Conversa efêmera na v1 (sem histórico persistido). O {@code @Size} é um
 * dos limites de entrada que, junto com o teto de rodadas de tool, fecham o vetor de custo/DoS antes da
 * quota por tenant (P1).
 */
public record AiChatRequest(
        @NotBlank(message = "message é obrigatório")
        @Size(max = 2000, message = "message não pode exceder 2000 caracteres")
        String message
) {
}
