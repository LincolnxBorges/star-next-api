package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationBranding;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.PermanentSendException;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.TenantWhatsAppSender;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Service;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.net.SocketTimeoutException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

/**
 * Roteamento e I/O: pega uma notificação {@code PENDENTE}, resolve o contexto do tenant, escolhe o
 * canal e traduz o desfecho numa transição de estado.
 *
 * <p>É aqui — e não no listener — que mora o lookup de Unit/Tenant. O listener continua repassando
 * apenas o que vem no evento; este é um {@code @Service}, que legitimamente abre transações através do
 * {@code NotificationContextResolver}. A regra "listener só usa dados do evento" permanece literal.
 *
 * <p>Nenhum estado é escrito diretamente: toda transição passa pelo {@link NotificationOutbox}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationDispatcher {

    private final NotificationRepository notificationRepository;
    private final NotificationContextResolver contextResolver;
    private final NotificationOutbox outbox;
    private final Optional<EmailService> emailService;
    private final TenantWhatsAppSender whatsAppSender;
    private final ObjectMapper objectMapper;
    private final NotificationConfig notificationConfig;

    /** Entrada do job de retry: o lote já foi reivindicado, cada linha vai para o pool assíncrono. */
    @Async("notificationExecutor")
    public void dispatchAsync(UUID notificationId) {
        dispatch(notificationId);
    }

    /**
     * Entrada do caminho quente (já dentro da thread {@code @Async} do listener).
     *
     * <p>Nunca lança: uma exceção escapando daqui mataria a task sem deixar rastro, que é exatamente o
     * comportamento que esta v2 existe para eliminar. Tudo vira transição registrada.
     */
    public void dispatch(UUID notificationId) {
        // findById abre e fecha sua própria transação (repositório Spring Data). A entidade volta
        // destacada — daqui para a frente só se lê o que já está materializado.
        Notification notification = notificationRepository.findById(notificationId).orElse(null);
        if (notification == null) {
            log.warn("Notificação {} não encontrada para dispatch", notificationId);
            return;
        }

        // getId() num proxy LAZY devolve o identificador sem inicializar o proxy — é o único acesso
        // permitido a notification.getUnit() fora de transação.
        Optional<NotificationContext> context = contextResolver.resolve(notification.getUnit().getId());
        if (context.isEmpty()) {
            // Unidade apagada entre o enqueue e o envio. Retentar não a traz de volta.
            outbox.markPermanentFailure(notificationId,
                    "Unidade " + notification.getUnit().getId() + " não encontrada ao despachar a notificação.");
            return;
        }

        try {
            String providerMessageId = switch (notification.getChannel()) {
                case EMAIL -> sendEmail(notification, context.get());
                case WHATSAPP -> whatsAppSender.send(notification, context.get());
            };
            outbox.markSent(notificationId, providerMessageId);
        } catch (Exception e) {
            if (isRetryable(e)) {
                log.warn("Falha transitória ao enviar notificação {} ({}): {}",
                        notificationId, notification.getChannel(), e.getMessage());
                outbox.markRetry(notificationId, describe(e));
            } else {
                log.error("Falha permanente ao enviar notificação {} ({}): {}",
                        notificationId, notification.getChannel(), e.getMessage());
                outbox.markPermanentFailure(notificationId, describe(e));
            }
        }
    }

    private String sendEmail(Notification notification, NotificationContext context) {
        EmailService service = emailService.orElseThrow(() -> new PermanentSendException(
                "Envio de e-mail não configurado nesta instância (app.resend.api-key ausente)."));

        // O branding é aplicado AGORA, não no enqueue: um retry depois de o tenant corrigir a cor ou o
        // logo já sai com a configuração nova. É por isso que a coluna guarda as variáveis, não o HTML.
        Map<String, Object> vars = NotificationBranding.apply(
                deserializeVars(notification.getPayload()), context, notification.getType(),
                notificationConfig.getPublicBaseUrl());
        // O <title> do HTML: alguns clientes o usam como texto de pré-visualização.
        vars.put("emailSubject", notification.getSubject());

        return service.send(
                notification.getRecipient(),
                notification.getSubject(),
                notification.getType().emailTemplate(),
                vars,
                context.emailFromAddress(),
                context.emailFromName(),
                // A mesma URL que o rodapé mostra vai também no header List-Unsubscribe. O branding já
                // a montou (e já decidiu se ela existe); reaproveitar o valor é o que garante que o
                // botão nativo do cliente de e-mail e o link do rodapé nunca divirjam.
                (String) vars.get("unsubscribeUrl"),
                // Chave de idempotência = id da LINHA, não da tentativa: é o que faz a reentrega de
                // um envio que expirou por timeout (mas que a Resend tinha processado) não virar um
                // segundo e-mail para o associado.
                notification.getId().toString());
    }

    private Map<String, Object> deserializeVars(String payload) {
        if (payload == null || payload.isBlank()) {
            return Map.of();
        }
        try {
            return objectMapper.readValue(payload, new TypeReference<Map<String, Object>>() {});
        } catch (Exception e) {
            // Payload corrompido degrada o template (variáveis vazias), mas não impede o envio — e o
            // rodapé/branding, que vêm do contexto, continuam corretos.
            log.warn("Payload da notificação ilegível, seguindo sem as variáveis do gatilho: {}", e.getMessage());
            return Map.of();
        }
    }

    /**
     * Classificação de erro — o que decide entre reagendar e desistir.
     *
     * <p>Retentável: rede (timeout, {@code IOException}), 5xx e 429. São estados do <b>provedor</b>, e
     * o provedor volta. Permanente: 4xx (menos 429), destinatário inválido, tenant sem template HSM.
     * São estados da <b>requisição</b>, e repeti-la só gasta tentativa e reputação do remetente.
     *
     * <p>Os dois canais chegam aqui pelo mesmo tipo de exceção desde que o e-mail saiu do SDK da
     * Resend (ver {@code ResendEmailClient}): antes havia um ramo à parte que extraía o status de
     * dentro do <b>texto</b> da {@code ResendException} por regex, porque o SDK não o expunha. Com
     * {@code RestClient} nos dois lados, o status é o do protocolo — e o timeout que os clientes
     * ganharam chega como {@code ResourceAccessException} sobre {@code SocketTimeoutException},
     * portanto <b>retentável</b>: uma chamada que estourou o teto vira backoff, não falha terminal.
     */
    static boolean isRetryable(Throwable e) {
        for (Throwable current = e; current != null; current = current.getCause()) {
            if (current instanceof PermanentSendException) {
                return false;
            }
            if (current instanceof HttpClientErrorException.TooManyRequests) {
                return true;
            }
            if (current instanceof HttpClientErrorException) {
                return false;
            }
            if (current instanceof HttpServerErrorException
                    || current instanceof ResourceAccessException
                    || current instanceof SocketTimeoutException
                    || current instanceof IOException) {
                return true;
            }
        }
        // Desconhecido é tratado como transitório: o backoff limita o custo do erro (no máximo
        // maxAttempts tentativas), enquanto desistir de um erro que era transitório perde a
        // notificação de vez.
        return true;
    }

    private static String describe(Throwable e) {
        return e.getClass().getSimpleName() + ": " + e.getMessage();
    }
}
