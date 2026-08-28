package br.com.starprotecaoai.starprotecaoapi.notification.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

/**
 * Repositório de {@link Notification}.
 *
 * <p>{@code JpaSpecificationExecutor} é obrigatório: o endpoint de histórico monta o filtro com
 * {@code DataScopeSpecs.inUnit(unitId)} combinado a status/tipo/canal/janela de datas, no mesmo molde
 * de {@code AuditLogService.buildSpecification}.
 */
public interface NotificationRepository extends JpaRepository<Notification, UUID>, JpaSpecificationExecutor<Notification> {

    /**
     * Checagem prévia de idempotência dos gatilhos por job.
     *
     * <p>É <b>otimização</b>, não garantia: com duas máquinas rodando o mesmo {@code @Scheduled} às
     * 04:00, as duas podem responder "não existe" antes de qualquer INSERT. Quem garante é o índice
     * único parcial {@code uq_notifications_dedupe_key} — ver {@code NotificationOutbox.enqueue}.
     */
    boolean existsByDedupeKey(String dedupeKey);

    /** Busca escopada por unidade — o histórico nunca carrega notificação de outra unidade. */
    Optional<Notification> findByIdAndUnitId(UUID id, UUID unitId);
}
