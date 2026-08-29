package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

/**
 * Reentrega o que ficou para trás.
 *
 * <p>Responsabilidade única: <b>agendar</b>. Não sabe redigir, não sabe enviar e não sabe calcular
 * backoff — reivindica um lote e entrega ao dispatcher. É o que mantém o {@code NotificationService}
 * fora desta história: ele nem importa esta classe.
 *
 * <p>A cada 5 minutos, o dia todo. O custo por ciclo é uma varredura do índice parcial
 * {@code idx_notifications_retry}, que só contém linhas elegíveis — barata mesmo quando a tabela
 * estiver dominada por {@code ENVIADO}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationRetryJob {

    private final NotificationRepository notificationRepository;
    private final NotificationDispatcher dispatcher;
    private final NotificationConfig notificationConfig;

    @Scheduled(cron = "${app.notification.retry.cron:0 */5 * * * *}")
    public void retryPending() {
        UUID claim = UUID.randomUUID();
        OffsetDateTime now = OffsetDateTime.now();
        // O claim roda na transação própria (e curta) declarada em NotificationRepository.claimBatch.
        // O lease deixa o lote invisível para a outra máquina; se este processo morrer no meio, as
        // linhas voltam sozinhas à fila quando ele expirar.
        int claimed = notificationRepository.claimBatch(
                claim,
                now,
                now.plus(notificationConfig.getRetry().getLeaseDuration()),
                notificationConfig.getRetry().getBatchSize());
        if (claimed == 0) {
            return;
        }

        log.info("Retry de notificações: {} reivindicadas com claim {}", claimed, claim);
        // I/O FORA da transação do claim: a transação que reivindica é curta e fecha antes de qualquer
        // chamada à Resend/Meta. Segurar a transação durante o envio prenderia conexão do pool pelo
        // tempo de rede do provedor — e, num provedor lento, derrubaria o pool inteiro.
        List<Notification> batch = notificationRepository.findByClaimToken(claim);
        for (Notification notification : batch) {
            dispatcher.dispatch(notification.getId());
        }
    }
}
