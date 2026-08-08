package br.com.starprotecaoai.starprotecaoapi.shared.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;

/**
 * Resultado do envio do formulário público. O passo 3 tem <b>duas saídas legítimas</b>, e o front
 * precisa saber qual aconteceu para escolher entre mostrar o preço ou prometer contato:
 *
 * <pre>
 * lookup ✅            → COTACAO  → Quotation PENDING, com preço
 * lookup ❌ saveAsLead → LEAD     → contato capturado, "um vendedor entrará em contato"
 * lookup ❌ BLACKLISTED→ 400      → encerra, sem captura
 * </pre>
 *
 * <p>Um dos dois campos vem sempre {@code null}. A alternativa — dois endpoints — obrigaria o front a
 * saber de antemão qual chamar, e ele não sabe: quem decide é o lookup, no servidor.
 *
 * <p>{@code lead} <b>não devolve o id</b> do registro criado. O visitante anônimo não tem o que fazer
 * com um identificador interno, e não expor é mais barato que decidir depois quem pode lê-lo.
 */
public record PublicFunnelResponse(
        Outcome outcome,
        QuotationResponse quotation,
        LeadCaptured lead
) {
    public enum Outcome { COTACAO, LEAD }

    /** {@code reason} deixa a landing ajustar a copy — "acima do nosso limite" ≠ "placa não localizada". */
    public record LeadCaptured(VehicleLookupError reason, String message) {}

    public static PublicFunnelResponse ofQuotation(QuotationResponse quotation) {
        return new PublicFunnelResponse(Outcome.COTACAO, quotation, null);
    }

    public static PublicFunnelResponse ofLead(VehicleLookupError reason, String message) {
        return new PublicFunnelResponse(Outcome.LEAD, null, new LeadCaptured(reason, message));
    }
}
