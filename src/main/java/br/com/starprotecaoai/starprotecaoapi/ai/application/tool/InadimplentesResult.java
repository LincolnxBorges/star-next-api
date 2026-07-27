package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;

/**
 * Lista de mensalidades/lançamentos VENCIDOS no escopo. {@code totalVencidas} é a contagem total; {@code items}
 * é o topo (mais antigos primeiro), limitado para controlar tokens. Nomes/números vêm do JSON (render determinístico).
 *
 * @param totalVencidas total de lançamentos vencidos no escopo (pode ser maior que {@code items.size()})
 * @param items         topo por vencimento mais antigo
 */
public record InadimplentesResult(long totalVencidas, List<Item> items) {

    /**
     * @param entryId        id do lançamento (para registrar_pagamento depois)
     * @param amount         valor
     * @param dueDate        vencimento
     * @param diasEmAtraso   dias desde o vencimento
     * @param contractNumber nº do contrato (null se lançamento avulso)
     * @param customerName   associado (null se sem contrato)
     */
    public record Item(
            String entryId,
            BigDecimal amount,
            OffsetDateTime dueDate,
            long diasEmAtraso,
            String contractNumber,
            String customerName
    ) {
    }
}
