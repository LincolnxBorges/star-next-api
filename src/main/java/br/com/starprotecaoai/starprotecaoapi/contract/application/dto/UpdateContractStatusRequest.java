package br.com.starprotecaoai.starprotecaoapi.contract.application.dto;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import jakarta.validation.constraints.NotNull;

public record UpdateContractStatusRequest(
    @NotNull ContractStatus status,
    String reason
) {}
