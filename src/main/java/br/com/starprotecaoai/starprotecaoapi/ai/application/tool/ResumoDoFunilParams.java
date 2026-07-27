package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de NEGÓCIO da tool {@code resumo_do_funil} — só o período. NÃO carrega identidade nem
 * escopo ({@code tenantId}/{@code unitId}/{@code sellerId}): esses vêm do escopo congelado, jamais do
 * modelo. O mapper estrito do gateway rejeita qualquer campo extra.
 *
 * @param period {@code hoje} | {@code semana} | {@code mes} — null/desconhecido cai no default {@code semana}
 */
public record ResumoDoFunilParams(String period) {
}
