package br.com.starprotecaoai.starprotecaoapi.shared.domain;

/**
 * Natureza de um {@link DataScope}: o recorte é de uma unidade ou da operadora inteira.
 *
 * <p>A escolha é feita UMA vez, na borda (controller ou {@code AiScopeFactory}), e nunca por quem
 * consome o escopo — no caminho da IA isso é literal: o LLM jamais decide escopo.
 */
public enum ScopeKind {
    /** Escopo de uma unidade (MANAGER/SELLER; ou OWNER/ADMIN numa unidade específica). */
    UNIT,
    /** Visão do tenant inteiro (todas as unidades) — restrita a OWNER/ADMIN. */
    TENANT
}
