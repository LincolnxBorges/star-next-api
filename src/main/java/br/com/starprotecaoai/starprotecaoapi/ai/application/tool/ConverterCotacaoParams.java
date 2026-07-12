package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Parâmetros de NEGÓCIO da tool {@code converter_cotacao}. Só o id da cotação — que o modelo resolve a
 * partir do contexto da conversa. NÃO carrega identidade nem escopo ({@code tenantId}/{@code unitId}/
 * {@code sellerId}): esses vêm do escopo congelado, jamais do modelo (o mapper estrito rejeita extras).
 *
 * @param quotationId UUID (em string) da cotação a converter
 */
public record ConverterCotacaoParams(String quotationId) {
}
