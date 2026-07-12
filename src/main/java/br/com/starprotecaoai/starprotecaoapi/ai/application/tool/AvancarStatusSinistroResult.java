package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;

/**
 * Resultado de {@code avancar_status_sinistro}. Tool DRAFT: NUNCA commita. Ou devolve a ação proposta de
 * mover o sinistro no fluxo ({@code draft_ready}) que o humano confirma no {@code ChangeSinistroStatusDialog}
 * → PUT status no endpoint já validado (que revalida a transição e seta {@code paidAt}); ou recusa e explica
 * ({@code cannot_advance}) — sinistro inexistente/fora do escopo, transição inválida ou campo obrigatório ausente.
 *
 * @param status {@code "draft_ready"} | {@code "cannot_advance"}
 * @param reason motivo da recusa (quando cannot_advance); null caso contrário
 * @param draft  ação proposta (quando draft_ready); null caso contrário
 */
public record AvancarStatusSinistroResult(String status, String reason, Draft draft) {

    public static AvancarStatusSinistroResult refuse(String reason) {
        return new AvancarStatusSinistroResult("cannot_advance", reason, null);
    }

    public static AvancarStatusSinistroResult draft(Draft draft) {
        return new AvancarStatusSinistroResult("draft_ready", null, draft);
    }

    /**
     * @param action         discriminador da ação para o front ({@code "advance_sinistro_status"})
     * @param sinistroId     id do sinistro
     * @param claimNumber    nº do sinistro (SIN-YYYY-NNNN) — legível ao usuário
     * @param customerName   associado
     * @param currentStatus  status atual (de onde sai)
     * @param targetStatus   status-alvo (para onde vai) — o dialog abre já nele
     * @param approvedAmount valor a aprovar (só quando targetStatus=APROVADO); null caso contrário
     * @param denialReason   motivo da negação (só quando targetStatus=NEGADO); null caso contrário
     * @param confirmVia     componente do front que confirma ({@code "ChangeSinistroStatusDialog"})
     */
    public record Draft(
            String action,
            String sinistroId,
            String claimNumber,
            String customerName,
            String currentStatus,
            String targetStatus,
            BigDecimal approvedAmount,
            String denialReason,
            String confirmVia
    ) {
    }
}
