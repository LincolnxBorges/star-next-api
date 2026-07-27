package br.com.starprotecaoai.starprotecaoapi.ai.domain;

/**
 * Natureza do escopo de dados congelado no {@link AiRequestScope}. A escolha é feita UMA vez, fora do
 * modelo (o LLM nunca decide escopo): unidade ativa vs. visão do tenant inteiro (só OWNER/ADMIN).
 */
public enum ScopeKind {
    /** Escopo de uma unidade (MANAGER/SELLER; ou OWNER/ADMIN numa unidade específica). */
    UNIT,
    /** Visão do tenant inteiro (todas as unidades) — restrita a OWNER/ADMIN. */
    TENANT
}
