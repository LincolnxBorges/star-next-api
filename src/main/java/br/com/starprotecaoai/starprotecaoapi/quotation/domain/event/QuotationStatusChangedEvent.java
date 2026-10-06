package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Mudança de status de uma cotação.
 *
 * <p>Carrega os IDs para a auditoria (síncrona) e os dados materializados para a notificação
 * (assíncrona, fora de transação com {@code open-in-view=false}, onde LAZY estoura).
 *
 * <p>Os valores e o descritivo do veículo entraram porque o e-mail ao associado <b>mostra a proposta
 * inteira</b> — adesão, mensalidade e participação. Sem eles o aviso seria "sua cotação foi
 * aprovada" e nada mais, obrigando o associado a ligar para saber quanto vai pagar.
 *
 * @param vehicleDescription "Honda Civic EXL 2021", já montado. Marca/modelo/ano são três campos
 *                           nuláveis em {@code Vehicle}; compor aqui evita repetir a lógica de
 *                           formatação em cada consumidor.
 * @param adhesionFeeDiscounted adesão a pagar na entrada; {@code null} quando a cotação não tem adesão.
 * @param participationAmount   participação estimada (FIPE da cotação x {@code participationRate}).
 * @param participationRate     % da FIPE; {@code null} em cotações anteriores à V58.
 * @param sellerName         o consultor que o associado procura em caso de dúvida. Nulável: cotação
 *                           pode existir sem vendedor atribuído.
 */
public record QuotationStatusChangedEvent(
        UUID quotationId,
        // Cotação não tem número sequencial; a placa é o identificador humano usado na auditoria.
        String vehiclePlate,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        QuotationStatus oldStatus,
        QuotationStatus newStatus,
        UUID tenantId,
        UUID unitId,
        String vehicleDescription,
        BigDecimal monthlyFee,
        BigDecimal adhesionFeeDiscounted,
        BigDecimal participationAmount,
        BigDecimal participationRate,
        OffsetDateTime expiresAt,
        String sellerName
) {}
