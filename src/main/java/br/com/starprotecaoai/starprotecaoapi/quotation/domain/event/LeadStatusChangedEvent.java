package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;

import java.util.UUID;

/**
 * Mudança de status de um lead da landing pública.
 *
 * <p>Até a v2 do módulo de notificação este evento era publicado e <b>ninguém o consumia</b> — nem a
 * notificação, nem a auditoria. Agora tem dois consumidores: o {@code AuditLogListener} (síncrono,
 * fechando a lacuna de rastro) e o {@code LeadStatusNotificationListener} (assíncrono, avisando o
 * vendedor dono do lead).
 *
 * <p>Os dados do vendedor vêm no mesmo shape de {@code LeadCapturedEvent}, e pelo mesmo motivo: o
 * listener é {@code @Async} e roda fora da transação, onde carregar {@code Seller} → {@code User}
 * estouraria com {@code open-in-view=false}.
 *
 * @param sellerId    nulável — unidade sem vendedor ativo na fila do round-robin ainda captura leads.
 * @param actorUserId quem fez a mudança. Serve para <b>não</b> notificar o vendedor sobre a própria
 *                    ação: e-mail para quem acabou de clicar é o ruído que treina o usuário a ignorar
 *                    notificações.
 */
public record LeadStatusChangedEvent(
        UUID leadId,
        // Lead não tem número sequencial; a placa é o identificador humano, como em QuotationStatusChangedEvent.
        String vehiclePlate,
        String customerName,
        String customerEmail,
        String customerPhone,
        LeadStatus oldStatus,
        LeadStatus newStatus,
        UUID tenantId,
        UUID unitId,
        UUID sellerId,
        UUID sellerUserId,
        String sellerName,
        String sellerEmail,
        String sellerPhone,
        boolean sellerNotifyEmail,
        boolean sellerNotifyWhatsapp,
        UUID actorUserId
) {}
