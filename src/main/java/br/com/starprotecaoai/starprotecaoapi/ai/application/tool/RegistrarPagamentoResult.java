package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Resultado de {@code registrar_pagamento}. Tool DRAFT: nunca commita. Ou devolve a ação proposta de marcar o
 * lançamento como PAGO ({@code draft_ready}) que o humano confirma no dialog → PUT status=PAGO no endpoint já
 * validado; ou recusa e explica ({@code cannot_register}) — lançamento inexistente/fora do escopo, já pago ou
 * cancelado.
 *
 * @param status {@code "draft_ready"} | {@code "cannot_register"}
 * @param reason motivo da recusa (quando cannot_register); null caso contrário
 * @param draft  ação proposta (quando draft_ready); null caso contrário
 */
public record RegistrarPagamentoResult(String status, String reason, Draft draft) {

    public static RegistrarPagamentoResult refuse(String reason) {
        return new RegistrarPagamentoResult("cannot_register", reason, null);
    }

    public static RegistrarPagamentoResult draft(Draft draft) {
        return new RegistrarPagamentoResult("draft_ready", null, draft);
    }

    public record Draft(
            String action,
            String entryId,
            BigDecimal amount,
            OffsetDateTime dueDate,
            String contractNumber,
            String customerName,
            String targetStatus,
            String confirmVia
    ) {
    }
}
