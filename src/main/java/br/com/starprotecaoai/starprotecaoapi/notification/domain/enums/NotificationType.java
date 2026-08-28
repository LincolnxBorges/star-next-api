package br.com.starprotecaoai.starprotecaoapi.notification.domain.enums;

/**
 * O gatilho de negócio da notificação — e, junto, o template de e-mail que o renderiza.
 *
 * <p>Um enum só, e não um par "evento" + "template" em campos separados: seriam dois valores que
 * precisam concordar, com nada garantindo que concordem. Aqui o template é função do tipo.
 *
 * <p>{@link #audience()} distingue quem recebe. Não é decoração: o público muda a regra de envio —
 * para {@code SELLER} valem as preferências {@code notifyEmail}/{@code notifyWhatsapp} da entidade
 * {@code Seller} (canal desligado é decisão do vendedor), enquanto o associado ({@code CUSTOMER})
 * ainda não tem preferências (ver "Fora de escopo" no plano: opt-out do associado é a próxima feature,
 * e é bloqueador do WhatsApp por exigência de opt-in da Meta).
 *
 * <p>{@code PAYMENT_DUE_SOON} e {@code PAYMENT_OVERDUE} compartilham o mesmo template: o layout é
 * idêntico e só o tom muda (variável {@code tone}). São dois tipos, e não um, porque o filtro do
 * histórico precisa distingui-los.
 */
public enum NotificationType {

    SINISTRO_STATUS("sinistro-status", Audience.CUSTOMER),
    CONTRACT_STATUS("contract-status", Audience.CUSTOMER),
    CONTRACT_WELCOME("contract-welcome", Audience.CUSTOMER),
    QUOTATION_DECISION("quotation-decision", Audience.CUSTOMER),
    SELLER_OPPORTUNITY("seller-opportunity", Audience.SELLER),
    LEAD_STATUS_SELLER("lead-status-seller", Audience.SELLER),
    PAYMENT_DUE_SOON("payment-reminder", Audience.CUSTOMER),
    PAYMENT_OVERDUE("payment-reminder", Audience.CUSTOMER);

    private final String emailTemplate;
    private final Audience audience;

    NotificationType(String emailTemplate, Audience audience) {
        this.emailTemplate = emailTemplate;
        this.audience = audience;
    }

    /** Nome do template Thymeleaf, sem o prefixo {@code email/} e sem a extensão. */
    public String emailTemplate() {
        return emailTemplate;
    }

    /** Quem recebe: o associado (externo) ou o vendedor (interno). */
    public Audience audience() {
        return audience;
    }

    /** Destinatário da notificação. Interno ao tipo — não é coluna, é característica dele. */
    public enum Audience {
        CUSTOMER,
        SELLER
    }
}
