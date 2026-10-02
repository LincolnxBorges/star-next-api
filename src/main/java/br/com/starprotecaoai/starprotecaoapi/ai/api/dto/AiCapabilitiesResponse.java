package br.com.starprotecaoai.starprotecaoapi.ai.api.dto;

import java.util.List;

/**
 * O que o assistente oferece a quem pergunta, sem invocar o modelo.
 *
 * @param enabled o assistente existe neste ambiente (há {@code ANTHROPIC_API_KEY}) e atende este usuário
 * @param tools   nomes das tools que o papel/escopo do JWT pode invocar, na ordem do catálogo; vazio quando
 *                {@code enabled} é {@code false}
 */
public record AiCapabilitiesResponse(boolean enabled, List<String> tools) {

    public static AiCapabilitiesResponse disabled() {
        return new AiCapabilitiesResponse(false, List.of());
    }
}
