package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;

import java.util.Map;
import java.util.UUID;

/**
 * A intenção de notificar alguém, antes de virar linha no banco.
 *
 * <p>Tudo já materializado: quem monta este record está dentro de uma transação (ou tem os dados do
 * evento em mãos), e quem o consome — o {@code NotificationOutbox} — não pode depender de relação
 * LAZY, porque roda em thread {@code @Async} com {@code open-in-view=false}.
 *
 * @param vars      variáveis do template Thymeleaf. Serializadas em JSON na coluna {@code payload};
 *                  o branding do tenant é acrescentado depois, no dispatch, para que o retry pegue a
 *                  configuração corrigida.
 * @param dedupeKey chave de idempotência dos gatilhos por job ({@code "FIN_DUE_SOON:<entryId>"}).
 *                  {@code null} nos gatilhos por evento, que já são únicos por transição.
 */
public record NotificationRequest(
        UUID tenantId,
        UUID unitId,
        NotificationChannel channel,
        NotificationType type,
        NotificationSourceType sourceType,
        UUID sourceId,
        String recipient,
        String recipientName,
        String subject,
        String body,
        Map<String, Object> vars,
        String dedupeKey
) {}
