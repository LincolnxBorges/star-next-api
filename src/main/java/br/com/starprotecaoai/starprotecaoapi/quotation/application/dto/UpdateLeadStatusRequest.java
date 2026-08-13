package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

/**
 * {@code discardReason} não é {@code @NotBlank} aqui porque só é obrigatório quando o alvo é
 * {@code DESCARTADO} — condicional que o service valida, no mesmo padrão do {@code rejectionReason} de
 * {@link UpdateQuotationStatusRequest}. Bean Validation não expressa "obrigatório se" sem validador
 * próprio, e quem manda na regra é a máquina de estados.
 */
public record UpdateLeadStatusRequest(
        @NotNull LeadStatus status,
        @Size(max = 255) String discardReason
) {}
