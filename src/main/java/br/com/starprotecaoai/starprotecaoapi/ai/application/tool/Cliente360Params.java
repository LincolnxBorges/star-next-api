package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code cliente_360}. String, sem identidade/escopo: o escopo (unidade / vendedor) vem congelado
 * do gateway. Se o termo casar vários associados, a tool devolve candidatos para desambiguar — nunca escolhe
 * sozinha.
 *
 * @param query      nome, CPF, telefone do associado ou nº de contrato ({@code YYYY-NNNN}) dele
 * @param customerId id do associado (de um candidato devolvido antes) — resolução exata; tem prioridade sobre
 *                   {@code query}
 */
public record Cliente360Params(String query, String customerId) {
}
