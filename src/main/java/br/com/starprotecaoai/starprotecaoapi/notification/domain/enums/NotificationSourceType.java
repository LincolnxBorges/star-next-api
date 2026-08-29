package br.com.starprotecaoai.starprotecaoapi.notification.domain.enums;

/**
 * Entidade de domínio que originou a notificação.
 *
 * <p>Junto com {@code sourceId} forma a referência polimórfica que responde "quais avisos saíram
 * sobre ESTE contrato/sinistro/lançamento?" — a aba de histórico da entidade de origem. Não é FK:
 * uma FK por tipo de origem obrigaria cinco colunas nuláveis e um CHECK garantindo que só uma esteja
 * preenchida, sem ganho real (a notificação é registro histórico e não deve sumir junto com a origem).
 */
public enum NotificationSourceType {
    QUOTATION,
    LEAD,
    CONTRACT,
    SINISTRO,
    FINANCIAL_ENTRY
}
