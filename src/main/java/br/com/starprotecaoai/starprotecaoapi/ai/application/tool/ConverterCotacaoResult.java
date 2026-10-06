package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.math.BigDecimal;

/**
 * Resultado de {@code converter_cotacao}. É uma tool DRAFT: nunca commita. Ou devolve uma AÇÃO PROPOSTA
 * ({@code status = "draft_ready"}, {@code draft} preenchido) que o front confirma no
 * {@code ChangeQuotationStatusDialog} → PUT status→CONVERTED no endpoint já validado; ou recusa e explica
 * ({@code status = "cannot_convert"}, {@code reason} preenchido) — cotação inexistente/de outro escopo,
 * não-APROVADA ou expirada. A escrita real NUNCA passa pelo LLM.
 *
 * @param status {@code "draft_ready"} | {@code "cannot_convert"}
 * @param reason motivo da recusa (quando {@code cannot_convert}); null caso contrário
 * @param draft  ação proposta (quando {@code draft_ready}); null caso contrário
 */
public record ConverterCotacaoResult(String status, String reason, Draft draft) {

    public static ConverterCotacaoResult refuse(String reason) {
        return new ConverterCotacaoResult("cannot_convert", reason, null);
    }

    public static ConverterCotacaoResult draft(Draft draft) {
        return new ConverterCotacaoResult("draft_ready", null, draft);
    }

    /**
     * Ação proposta de conversão. Os números vêm do JSON (render determinístico no front); o modelo só narra.
     * {@code confirmVia} diz ao front qual componente já existente abrir para a confirmação humana.
     * {@code adhesionFeeDiscounted} é a adesão que será lançada na conversão; {@code null} = sem adesão.
     */
    public record Draft(
            String action,
            String quotationId,
            String customerName,
            String vehiclePlate,
            BigDecimal monthlyFee,
            BigDecimal adhesionFeeDiscounted,
            String confirmVia
    ) {
    }
}
