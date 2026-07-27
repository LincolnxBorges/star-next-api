package br.com.starprotecaoai.starprotecaoapi.ai.domain;

/**
 * Natureza de uma tool no catálogo. Leitura executa direto; escrita nunca commita pelo LLM
 * (draft-and-confirm: a tool devolve uma ação proposta que o humano confirma na UI existente).
 */
public enum ToolNature {
    READ,
    DRAFT
}
