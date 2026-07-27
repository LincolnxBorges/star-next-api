package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code navegar} — o tipo de registro e a referência a resolver. Ambos String, sem escopo:
 * o backend resolve dentro da unidade/vendedor congelados. A tool não muta nada; só devolve o alvo resolvido
 * (tipo + id + rótulo) para o front navegar.
 *
 * @param target tipo de registro: {@code contract} | {@code quotation} | {@code sinistro} | {@code customer}
 * @param ref    referência: nº de contrato (YYYY-NNNN), nº de sinistro (SIN-YYYY-NNNN), UUID, ou nome do associado
 */
public record NavegarParams(String target, String ref) {
}
