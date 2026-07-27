package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code oportunidades} — a janela (em dias) para considerar uma cotação PENDENTE "a expirar".
 * String (o schema à mão só suporta String); parse tolerante com default 3.
 *
 * @param withinDays janela em dias para "a expirar" (ex.: "3", "próximos 5 dias") — default 3
 */
public record OportunidadesParams(String withinDays) {
}
