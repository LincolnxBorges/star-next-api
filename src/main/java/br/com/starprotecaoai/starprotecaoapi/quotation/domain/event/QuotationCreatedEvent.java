package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;

import java.math.BigDecimal;
import java.util.UUID;

/**
 * Publicado quando uma cotação é criada — por qualquer caminho (painel, landing, WhatsApp Flows).
 *
 * <h2>O buraco que este evento fecha</h2>
 * {@code QuotationService.create} não publicava nada: o único {@code publishEvent} era o de mudança de
 * status. O round-robin atribuía um vendedor e <b>ninguém era avisado</b> — em cotação de landing, que
 * chega a qualquer hora e sem ninguém olhando a tela, isso é lead esfriando sozinho.
 *
 * <p>Carrega os dados que o consumidor precisa <b>já materializados</b>. O listener é {@code @Async} e
 * roda fora da transação ({@code open-in-view=false}), então tocar em relação LAZY da entidade de lá
 * lançaria {@code LazyInitializationException} — o mesmo motivo pelo qual
 * {@link QuotationStatusChangedEvent} também é achatado.
 *
 * <p>{@code sellerId} é sempre presente ({@code Quotation.seller} é {@code nullable = false}), mas
 * {@code sellerEmail}/{@code sellerPhone} podem faltar — são do {@code User} por trás do vendedor.
 */
public record QuotationCreatedEvent(
        UUID quotationId,
        String vehiclePlate,
        String customerName,
        String customerPhone,
        BigDecimal monthlyFee,
        UUID sellerId,
        String sellerName,
        String sellerEmail,
        String sellerPhone,
        boolean sellerNotifyEmail,
        boolean sellerNotifyWhatsapp,
        QuotationSource source,
        UUID tenantId,
        UUID unitId
) {}
