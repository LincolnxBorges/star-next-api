package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code indice_de_sinistralidade} — só o período (do numerador, por data de pagamento).
 * Sem identidade/escopo.
 *
 * @param period {@code hoje} | {@code semana} | {@code mes} — null/desconhecido cai no default {@code mes}
 */
public record IndiceSinistralidadeParams(String period) {
}
