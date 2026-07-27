package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code cliente_360} — só o termo de busca (nome, CPF ou telefone). String, sem identidade/
 * escopo: o escopo (unidade / vendedor) vem congelado do gateway. Se o termo casar vários associados, a tool
 * devolve candidatos para desambiguar — nunca escolhe sozinha.
 *
 * @param query nome, CPF ou telefone do associado a consultar
 */
public record Cliente360Params(String query) {
}
