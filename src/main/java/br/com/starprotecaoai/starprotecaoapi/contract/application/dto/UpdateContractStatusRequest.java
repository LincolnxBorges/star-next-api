package br.com.starprotecaoai.starprotecaoapi.contract.application.dto;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Size;

public record UpdateContractStatusRequest(
    @NotNull ContractStatus status,
    @Size(max = 500) String reason
) {}
