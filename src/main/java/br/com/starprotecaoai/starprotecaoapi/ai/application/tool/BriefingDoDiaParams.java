package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code briefing_do_dia} — nenhum. É um retrato do "agora" da operadora; cada bloco usa o
 * próprio período natural (funil = semana, financeiro = mês). Record vazio: o schema anunciado ao modelo
 * não aceita campo algum, e o escopo (unidade / vendedor) vem congelado do gateway.
 */
public record BriefingDoDiaParams() {
}
