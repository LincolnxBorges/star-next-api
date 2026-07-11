package br.com.starprotecaoai.starprotecaoapi.contract.domain.event;

import java.util.UUID;

/**
 * Publicado quando um contrato é criado a partir de uma cotação convertida
 * ({@code ContractService.createFromQuotation}). Diferente do {@code ContractStatusChangedEvent},
 * que só dispara em transições posteriores (ACTIVE↔SUSPENDED, →CANCELLED), este marca o nascimento
 * do contrato — gancho para efeitos de domínio na ativação (ex.: gerar adesão + 1ª mensalidade).
 *
 * Carrega apenas os IDs; o consumidor carrega o contrato (e sua cotação) para ler valores e associar a FK.
 */
public record ContractCreatedEvent(
        UUID contractId,
        UUID tenantId,
        UUID unitId
) {}
