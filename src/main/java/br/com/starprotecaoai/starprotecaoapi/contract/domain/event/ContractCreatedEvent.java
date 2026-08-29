package br.com.starprotecaoai.starprotecaoapi.contract.domain.event;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Contrato recém-criado a partir de uma cotação convertida.
 *
 * <p>Carrega os IDs <b>para o consumidor síncrono</b> — o {@code ContractFinancialListener} gera adesão
 * e 1ª mensalidade na mesma transação e só precisa de {@code contractId}/{@code unitId} — e os dados
 * materializados <b>para o assíncrono</b>: o listener de boas-vindas roda em outra thread, depois do
 * commit e fora de transação ({@code open-in-view=false}), onde tocar relação LAZY estoura.
 *
 * <p>Enriquecer este record em vez de criar um segundo evento é o padrão do repo
 * ({@code QuotationCreatedEvent}, {@code LeadCapturedEvent}) e é aditivo para quem já o lê: o
 * {@code ContractFinancialListener} não muda uma linha. Existe um único publicador
 * ({@code ContractService.createFromQuotation}), e lá todos estes campos já estão carregados.
 */
public record ContractCreatedEvent(
        UUID contractId,
        UUID tenantId,
        UUID unitId,
        String contractNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        String vehiclePlate,
        BigDecimal monthlyFee,
        OffsetDateTime startedAt
) {}
