package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de NEGÓCIO de {@code avancar_status_sinistro} — todos String (o schema à mão do gateway só
 * suporta String; valores numéricos vêm em texto e são parseados na tool). NÃO carrega identidade/escopo
 * ({@code tenantId}/{@code unitId}/{@code sellerId}): o escopo vem congelado do gateway, jamais do modelo.
 *
 * @param sinistroId     nº do sinistro ({@code SIN-YYYY-NNNN}) ou UUID (em string) — a tool resolve os dois
 * @param targetStatus   status-alvo: {@code EM_ANALISE} | {@code APROVADO} | {@code NEGADO} | {@code PAGO}
 * @param reason         motivo — obrigatório ao NEGAR (vira {@code denialReason}); ignorado nos demais
 * @param approvedAmount valor aprovado (ex.: "5000", "5.000,00") — obrigatório ao APROVAR; ignorado nos demais
 */
public record AvancarStatusSinistroParams(
        String sinistroId,
        String targetStatus,
        String reason,
        String approvedAmount
) {
}
