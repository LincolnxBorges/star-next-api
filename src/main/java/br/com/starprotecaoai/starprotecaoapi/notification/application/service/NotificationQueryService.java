package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeSpecs;
import jakarta.persistence.EntityNotFoundException;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * Consulta do histórico de notificações — a resposta para "o associado foi avisado?".
 *
 * <p>Leitura sempre escopada por unidade via {@code DataScopeSpecs.inUnit}: a tabela guarda e-mail e
 * telefone de associados, e uma listagem sem escopo seria vazamento entre unidades do mesmo tenant.
 */
@Service
@RequiredArgsConstructor
public class NotificationQueryService {

    private final NotificationRepository notificationRepository;
    private final NotificationDispatcher dispatcher;
    private final NotificationOutbox outbox;

    @Transactional(readOnly = true)
    public Page<NotificationResponse> list(UUID unitId, NotificationStatus status, NotificationChannel channel,
                                           NotificationType type, UUID sourceId,
                                           OffsetDateTime startDate, OffsetDateTime endDate,
                                           Pageable pageable) {
        return notificationRepository
                .findAll(buildSpecification(unitId, status, channel, type, sourceId, startDate, endDate), pageable)
                .map(NotificationQueryService::toResponse);
    }

    @Transactional(readOnly = true)
    public NotificationResponse get(UUID unitId, UUID notificationId) {
        return toResponse(loadScoped(unitId, notificationId));
    }

    /**
     * Recoloca na fila uma notificação que já desistiu, e dispara o envio.
     *
     * <p>⚠️ <b>Não é {@code @Transactional}, e isso é deliberado.</b> O {@code dispatchAsync} dispara
     * outra thread imediatamente; se o requeue ainda estivesse numa transação aberta, o dispatcher
     * poderia ler a linha <i>antiga</i> (ainda {@code FALHOU}, com {@code attempts} cheio) ou nem
     * enxergar a mudança. O {@code outbox.requeue} — bean separado, transação própria — commita antes
     * de a thread de envio existir.
     */
    public NotificationResponse retry(UUID unitId, UUID notificationId) {
        // Carrega escopado ANTES de mexer: o outbox trabalha por id e não conhece unidade, então é aqui
        // que se garante que a notificação pertence à unidade da rota.
        Notification notification = loadScoped(unitId, notificationId);

        outbox.requeue(notification.getId());

        // Assíncrono: o operador não espera a Resend/Meta responderem para ver a tela voltar. Se a task
        // for descartada por saturação, a linha já está PENDENTE e o job a recolhe no próximo ciclo.
        dispatcher.dispatchAsync(notification.getId());
        return get(unitId, notificationId);
    }

    private Notification loadScoped(UUID unitId, UUID notificationId) {
        return notificationRepository.findByIdAndUnitId(notificationId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Notificação não encontrada: " + notificationId));
    }

    /**
     * {@code inUnit} + os filtros do painel. {@code withStatus} e {@code withType} já existem em
     * {@code DataScopeSpecs}; canal e janela de datas ficam locais, no molde de
     * {@code AuditLogService.buildSpecification}.
     */
    private Specification<Notification> buildSpecification(UUID unitId, NotificationStatus status,
                                                           NotificationChannel channel, NotificationType type,
                                                           UUID sourceId, OffsetDateTime startDate,
                                                           OffsetDateTime endDate) {
        Specification<Notification> spec = DataScopeSpecs.inUnit(unitId);

        if (status != null) {
            spec = spec.and(DataScopeSpecs.withStatus(status));
        }
        if (type != null) {
            spec = spec.and(DataScopeSpecs.withType(type));
        }

        return spec.and((root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            if (channel != null) {
                predicates.add(cb.equal(root.get("channel"), channel));
            }
            if (sourceId != null) {
                predicates.add(cb.equal(root.get("sourceId"), sourceId));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), endDate));
            }
            return cb.and(predicates.toArray(new Predicate[0]));
        });
    }

    private static NotificationResponse toResponse(Notification notification) {
        return new NotificationResponse(
                notification.getId(),
                notification.getChannel(),
                notification.getType(),
                notification.getStatus(),
                notification.getRecipient(),
                notification.getRecipientName(),
                notification.getSubject(),
                notification.getBody(),
                notification.getSourceType(),
                notification.getSourceId(),
                notification.getAttempts(),
                notification.getLastAttemptAt(),
                notification.getNextAttemptAt(),
                notification.getSentAt(),
                notification.getErrorMessage(),
                notification.getProviderMessageId(),
                notification.getCreatedAt());
    }
}
