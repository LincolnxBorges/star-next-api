package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.ThreadLocalRandom;

/**
 * A <b>única</b> classe que escreve em {@code notifications}.
 *
 * <p>Concentrar aqui insert, contagem de tentativas, backoff e transições é o que faz o invariante de
 * {@link NotificationStatus} valer de verdade — espalhado por services, "PENDENTE com next_attempt_at
 * nulo" apareceria na primeira distração e a linha ficaria presa para sempre.
 *
 * <p>As marcações são {@code REQUIRES_NEW} de propósito: o dispatcher as chama de dentro de fluxos
 * assíncronos, e o registro de "falhou por isto" precisa sobreviver mesmo que a transação chamadora
 * role para trás. Um retry perdido é aborrecimento; um retry <b>invisível</b> é o bug que este módulo
 * inteiro existe para eliminar.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationOutbox {

    private final NotificationRepository notificationRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;
    private final NotificationConfig notificationConfig;
    private final ObjectMapper objectMapper;

    /**
     * Cria a linha em {@code PENDENTE}, pronta para o dispatch imediato ou para o job de retry.
     *
     * @return o id da notificação criada, ou {@link Optional#empty()} se a {@code dedupeKey} já existia
     *         — isto é, se outro ciclo (ou a outra máquina) já enfileirou este mesmo aviso.
     */
    @Transactional
    public Optional<UUID> enqueue(NotificationRequest request) {
        if (request.dedupeKey() != null && notificationRepository.existsByDedupeKey(request.dedupeKey())) {
            log.debug("Notificação {} já enfileirada (dedupeKey={}), ignorando",
                    request.type(), request.dedupeKey());
            return Optional.empty();
        }

        Notification notification = Notification.builder()
                .tenant(tenantRepository.getReferenceById(request.tenantId()))
                .unit(unitRepository.getReferenceById(request.unitId()))
                .channel(request.channel())
                .type(request.type())
                .status(NotificationStatus.PENDENTE)
                .recipient(request.recipient())
                .recipientName(request.recipientName())
                .subject(request.subject())
                .body(request.body())
                .payload(serializeVars(request.vars()))
                .sourceType(request.sourceType())
                .sourceId(request.sourceId())
                .attempts(0)
                .nextAttemptAt(OffsetDateTime.now())
                .dedupeKey(request.dedupeKey())
                .build();

        try {
            return Optional.of(notificationRepository.saveAndFlush(notification).getId());
        } catch (DataIntegrityViolationException e) {
            // A checagem de existsByDedupeKey acima é otimização; ESTA é a garantia. Duas máquinas
            // rodam o job da madrugada ao mesmo tempo e podem passar as duas pela checagem — o índice
            // único parcial uq_notifications_dedupe_key deixa exatamente uma entrar. Colisão aqui é o
            // mecanismo funcionando, não erro: no-op.
            log.debug("Notificação {} perdeu a corrida de dedupeKey={}, ignorando",
                    request.type(), request.dedupeKey());
            return Optional.empty();
        }
    }

    /**
     * Recoloca na fila uma notificação que já tinha desistido (reenvio manual pelo painel).
     *
     * <p>Mora aqui, e não no {@code NotificationQueryService}, porque este é o único escritor da
     * tabela — é o que mantém o invariante de {@link NotificationStatus} verificável num lugar só.
     *
     * <p>Zera {@code attempts} de propósito: o operador só clica em "reenviar" depois de <b>corrigir</b>
     * algo (aprovar o template HSM, arrumar a chave da Resend). Herdar o contador da rodada anterior
     * faria a tentativa nova morrer no primeiro tropeço.
     *
     * @throws IllegalArgumentException se a notificação não está em {@code FALHOU} — {@code ENVIADO} já
     *         foi aceito pelo provedor (reenviar duplicaria a mensagem) e {@code PENDENTE} já está na
     *         fila. Vira 400 pelo {@code GlobalExceptionHandler}.
     */
    @Transactional
    public void requeue(UUID notificationId) {
        Notification notification = notificationRepository.findById(notificationId)
                .orElseThrow(() -> new EntityNotFoundException("Notificação não encontrada: " + notificationId));

        if (notification.getStatus() != NotificationStatus.FALHOU) {
            throw new IllegalArgumentException(
                    "Só é possível reenviar notificação com status FALHOU. Status atual: " + notification.getStatus());
        }

        notification.setStatus(NotificationStatus.PENDENTE);
        notification.setAttempts(0);
        notification.setNextAttemptAt(OffsetDateTime.now());
        notification.setErrorMessage(null);
        notification.setClaimToken(null);
        notificationRepository.save(notification);
    }

    /** Provedor aceitou. Terminal: nada mais a reagendar. */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markSent(UUID notificationId, String providerMessageId) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            n.setStatus(NotificationStatus.ENVIADO);
            n.setSentAt(OffsetDateTime.now());
            n.setProviderMessageId(providerMessageId);
            n.setNextAttemptAt(null);
            n.setClaimToken(null);
            n.setErrorMessage(null);
            notificationRepository.save(n);
        });
    }

    /**
     * Falha <b>transitória</b>: reagenda com backoff exponencial e jitter.
     *
     * <p>Se as tentativas já se esgotaram, degrada para {@link #markPermanentFailure} — a decisão de
     * desistir mora aqui, e não no job, para que o job não precise saber contar.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markRetry(UUID notificationId, String error) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            int attempts = n.getAttempts() == null ? 0 : n.getAttempts();
            n.setLastAttemptAt(OffsetDateTime.now());
            n.setErrorMessage(truncate(error));
            n.setClaimToken(null);

            if (attempts >= notificationConfig.getRetry().getMaxAttempts()) {
                n.setStatus(NotificationStatus.FALHOU);
                n.setNextAttemptAt(null);
                log.warn("Notificação {} esgotou {} tentativas, marcada FALHOU: {}",
                        notificationId, attempts, error);
            } else {
                n.setStatus(NotificationStatus.PENDENTE);
                n.setNextAttemptAt(OffsetDateTime.now().plus(backoffFor(attempts)));
            }
            notificationRepository.save(n);
        });
    }

    /**
     * Falha <b>permanente</b>: destinatário inválido, 4xx do provedor, tenant sem template HSM.
     * Retentar não muda o resultado e só queima reputação do número/domínio — {@code nextAttemptAt}
     * vai a {@code null} e a linha some da varredura do job.
     */
    @Transactional(propagation = Propagation.REQUIRES_NEW)
    public void markPermanentFailure(UUID notificationId, String error) {
        notificationRepository.findById(notificationId).ifPresent(n -> {
            n.setStatus(NotificationStatus.FALHOU);
            n.setLastAttemptAt(OffsetDateTime.now());
            n.setNextAttemptAt(null);
            n.setClaimToken(null);
            n.setErrorMessage(truncate(error));
            notificationRepository.save(n);
        });
    }

    /**
     * {@code base * 3^(attempts-1)}, com jitter de ±20%.
     *
     * <p>O jitter não é enfeite: sem ele, uma queda da Resend faz todas as notificações do minuto
     * falharem juntas e voltarem <b>juntas</b> exatamente 5 minutos depois, batendo no provedor que
     * ainda está se recuperando. Espalhar as tentativas é o que quebra esse thundering herd.
     *
     * @param attempts tentativas já consumidas (o claim incrementa antes do envio, então na 1ª
     *                 passada este valor é 1 e o expoente, 0).
     */
    Duration backoffFor(int attempts) {
        long baseMillis = notificationConfig.getRetry().getBaseBackoff().toMillis();
        int exponent = Math.max(0, attempts - 1);
        // Teto no expoente: sem ele, maxAttempts alto estoura o long antes de estourar a paciência.
        double factor = Math.pow(3, Math.min(exponent, 10));
        long millis = (long) (baseMillis * factor);
        double jitter = ThreadLocalRandom.current().nextDouble(0.8, 1.2);
        return Duration.ofMillis((long) (millis * jitter));
    }

    private String serializeVars(Map<String, Object> vars) {
        if (vars == null || vars.isEmpty()) {
            return null;
        }
        try {
            return objectMapper.writeValueAsString(vars);
        } catch (JsonProcessingException e) {
            // Payload é para re-render no retry; perdê-lo degrada o retry, não invalida a notificação.
            log.warn("Falha ao serializar variáveis da notificação: {}", e.getMessage());
            return null;
        }
    }

    /** {@code error_message} é TEXT, mas mensagem de stack inteira no histórico não ajuda ninguém. */
    private static String truncate(String error) {
        if (error == null) {
            return null;
        }
        return error.length() <= 1000 ? error : error.substring(0, 1000);
    }
}
