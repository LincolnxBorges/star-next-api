package br.com.starprotecaoai.starprotecaoapi.quotation.application.dto;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateQuotationStatusRequest(
    @NotNull QuotationStatus status,
    String rejectionReason
) {}
