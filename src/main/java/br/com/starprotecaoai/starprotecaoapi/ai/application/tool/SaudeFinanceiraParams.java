package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code saude_financeira} — só o período. Sem identidade/escopo (vêm do escopo congelado).
 *
 * @param period {@code hoje} | {@code semana} | {@code mes} — null/desconhecido cai no default {@code mes}
 */
public record SaudeFinanceiraParams(String period) {
}
