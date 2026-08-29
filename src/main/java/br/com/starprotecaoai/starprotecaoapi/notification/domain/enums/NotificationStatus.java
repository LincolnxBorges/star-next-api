package br.com.starprotecaoai.starprotecaoapi.notification.domain.enums;

/**
 * Estado de entrega de uma notificação.
 *
 * <p>O estado sozinho não diz tudo: a elegibilidade para retry é a combinação de {@code status} com
 * {@code nextAttemptAt}. Invariante do módulo:
 *
 * <table border="1">
 *   <caption>Invariante de estado</caption>
 *   <tr><th>status</th><th>significado</th><th>retentável?</th></tr>
 *   <tr><td>{@code PENDENTE} + {@code nextAttemptAt <= now()}</td>
 *       <td>na fila</td><td>sim, pelo {@code NotificationRetryJob}</td></tr>
 *   <tr><td>{@code PENDENTE} + {@code nextAttemptAt} futuro</td>
 *       <td>em backoff, ou sob lease de outra máquina</td><td>não agora</td></tr>
 *   <tr><td>{@code ENVIADO}</td>
 *       <td>o provedor aceitou ({@code providerMessageId} preenchido)</td><td>terminal</td></tr>
 *   <tr><td>{@code FALHOU}</td>
 *       <td>esgotou tentativas <b>ou</b> erro não-retentável</td>
 *       <td>terminal, {@code nextAttemptAt = NULL}</td></tr>
 * </table>
 *
 * <p>⚠️ {@code ENVIADO} significa "o provedor aceitou", <b>não</b> "o destinatário recebeu".
 * Confirmação de entrega dependeria de webhooks (Resend {@code email.delivered/bounced}, Meta
 * {@code statuses}), que estão deliberadamente fora do escopo desta entrega.
 */
public enum NotificationStatus {
    PENDENTE,
    ENVIADO,
    FALHOU
}
