package br.com.starprotecaoai.starprotecaoapi.notification.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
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

    /**
     * Reivindica atomicamente um lote de notificações elegíveis, marcando-as com {@code claim}.
     *
     * <p>É a peça que faz o retry funcionar com as duas máquinas que o {@code fly.toml} mantém de pé
     * ({@code min_machines_running = 2}) sem ShedLock no projeto. Três decisões embutidas, cada uma
     * resolvendo um modo de falha real:
     *
     * <ul>
     *   <li><b>{@code FOR UPDATE SKIP LOCKED}</b> — a segunda máquina pula as linhas travadas em vez de
     *       bloquear atrás delas. Sem isso, o segundo job dorme esperando o primeiro e as duas
     *       entregam o mesmo lote.</li>
     *   <li><b>{@code next_attempt_at = :lease}</b> (agora + lease) <b>no próprio claim</b> — se a
     *       máquina morrer no meio de um deploy da Fly, a linha volta a ser elegível sozinha ao fim do
     *       lease. Sem isso, um kill deixa a notificação presa em {@code PENDENTE} para sempre.</li>
     *   <li><b>{@code attempts + 1} no claim, não no resultado</b> — uma task que morre repetidamente
     *       consome tentativas e termina em {@code FALHOU}, em vez de girar em loop infinito.</li>
     * </ul>
     *
     * <p>{@code UPDATE ... RETURNING} foi descartado: {@code @Modifying} não devolve linhas de forma
     * portátil. Duas queries correlacionadas por {@code claim_token} são mais chatas e infinitamente
     * mais previsíveis.
     *
     * <p>Bulk update não dispara {@code @UpdateTimestamp} nem o optimistic locking, então
     * {@code updated_at} e {@code version} são bumpados à mão — mesmo cuidado de
     * {@code FinancialEntryRepository.markOverdue}.
     *
     * <p>{@code @Transactional} <b>no método do repositório</b>, e não no job: um {@code @Modifying}
     * exige transação, e a do job precisa fechar antes do envio — segurar a transação durante o I/O
     * com Resend/Meta prenderia uma conexão do pool pelo tempo de rede do provedor.
     *
     * @return quantas linhas este {@code claim} reivindicou.
     */
    @Transactional
    @Modifying(clearAutomatically = true)
    @Query(nativeQuery = true, value = """
            UPDATE notifications
               SET claim_token = :claim, attempts = attempts + 1, last_attempt_at = :now,
                   next_attempt_at = :lease, updated_at = :now, version = version + 1
             WHERE id IN (SELECT id FROM notifications
                           WHERE status = 'PENDENTE' AND next_attempt_at <= :now
                           ORDER BY next_attempt_at
                           LIMIT :batchSize
                           FOR UPDATE SKIP LOCKED)
            """)
    int claimBatch(@Param("claim") UUID claim,
                   @Param("now") OffsetDateTime now,
                   @Param("lease") OffsetDateTime lease,
                   @Param("batchSize") int batchSize);

    /** Recupera o lote recém-reivindicado. O I/O de envio acontece FORA da transação do claim. */
    List<Notification> findByClaimToken(UUID claimToken);
}
