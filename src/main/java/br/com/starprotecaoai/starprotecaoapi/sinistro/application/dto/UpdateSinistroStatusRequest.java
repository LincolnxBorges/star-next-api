package br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import jakarta.validation.constraints.NotNull;

import java.math.BigDecimal;

public record UpdateSinistroStatusRequest(
    @NotNull SinistroStatus status,
    BigDecimal approvedAmount,
    String denialReason
) {}
