package br.com.starprotecaoai.starprotecaoapi.ai.domain;

/**
 * Resultado de uma invocação de tool, registrado na auditoria (ai_tool_invocation) para TODA passagem
 * pelo gateway — inclusive as barradas.
 */
public enum AiInvocationOutcome {
    /** Executou e retornou payload. */
    SUCCESS,
    /** Barrada por RBAC ou escopo não suportado (fail-closed). */
    DENIED,
    /** Falhou (params inválidos, timeout, exceção do service). Nenhum detalhe interno vaza ao modelo. */
    ERROR
}
