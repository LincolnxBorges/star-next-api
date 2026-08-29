package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * O que o painel mostra sobre uma notificação.
 *
 * <p>Deliberadamente <b>não expõe</b>:
 * <ul>
 *   <li>{@code payload} — variáveis do template, dados que não precisam sair da API;</li>
 *   <li>{@code claimToken} e {@code dedupeKey} — mecânica interna do job, sem significado para quem
 *       está tentando descobrir se o associado foi avisado.</li>
 * </ul>
 *
 * <p>{@code errorMessage} e {@code providerMessageId}, ao contrário, <b>são</b> expostos: são
 * exatamente o que o suporte precisa para responder "por que não saiu?" e para cruzar com o painel da
 * Resend/Meta. É a razão de existir deste endpoint.
 */
public record NotificationResponse(
        UUID id,
        NotificationChannel channel,
        NotificationType type,
        NotificationStatus status,
        String recipient,
        String recipientName,
        String subject,
        String body,
        NotificationSourceType sourceType,
        UUID sourceId,
        Integer attempts,
        OffsetDateTime lastAttemptAt,
        OffsetDateTime nextAttemptAt,
        OffsetDateTime sentAt,
        String errorMessage,
        String providerMessageId,
        OffsetDateTime createdAt
) {}
