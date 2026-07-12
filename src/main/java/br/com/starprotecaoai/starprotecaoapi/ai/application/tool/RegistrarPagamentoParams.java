package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de {@code registrar_pagamento} — só o id do lançamento. Sem identidade/escopo.
 *
 * @param entryId UUID (em string) do lançamento financeiro a marcar como pago
 */
public record RegistrarPagamentoParams(String entryId) {
}
