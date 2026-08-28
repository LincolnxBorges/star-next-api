package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o lease do claim: a segunda máquina não reentrega o que a primeira já pegou.
 *
 * <p>Este é o teste que justifica a coluna {@code claim_token} existir. O {@code fly.toml} fixa
 * {@code min_machines_running = 2} e não há ShedLock no projeto — sem o {@code FOR UPDATE SKIP LOCKED}
 * e sem o lease escrito no próprio UPDATE, as duas máquinas rodam o mesmo {@code @Scheduled} aos 5
 * minutos e o associado recebe o aviso duas vezes.
 *
 * <p><b>Deliberadamente não é {@code @Transactional}:</b> o claim tem transação própria (declarada em
 * {@code NotificationRepository.claimBatch}), e envolver o teste numa transação externa mascararia
 * exatamente o comportamento sob teste.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class NotificationClaimIntegrationTest {

    private static final UUID SEEDED_OWNER_ID = UUID.fromString("a0000000-0000-0000-0000-000000000001");

    @Autowired private NotificationRepository notificationRepository;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private UnitRepository unitRepository;

    private Unit unit;

    @BeforeEach
    void setUp() {
        Tenant tenant = tenantRepository.save(Tenant.builder()
                .slug("claim-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Claim Test Tenant")
                .ownerId(SEEDED_OWNER_ID)
                .active(true)
                .build());
        unit = unitRepository.save(Unit.builder()
                .tenant(tenant)
                .slug("claim-u-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Claim Test Unit")
                .active(true)
                .build());
    }

    @Test
    void secondClaimFindsNothingBecauseTheFirstOneHoldsTheLease() {
        givenPendingNotifications(3);

        OffsetDateTime now = OffsetDateTime.now();
        UUID firstClaim = UUID.randomUUID();
        UUID secondClaim = UUID.randomUUID();

        int claimedByFirst = notificationRepository.claimBatch(firstClaim, now, now.plusMinutes(10), 50);
        int claimedBySecond = notificationRepository.claimBatch(secondClaim, now, now.plusMinutes(10), 50);

        assertThat(claimedByFirst).isEqualTo(3);
        assertThat(claimedBySecond).isZero();
        assertThat(notificationRepository.findByClaimToken(firstClaim)).hasSize(3);
        assertThat(notificationRepository.findByClaimToken(secondClaim)).isEmpty();
    }

    /** O claim consome uma tentativa: task que morre repetidamente termina em FALHOU, não em loop. */
    @Test
    void claimingConsumesAnAttemptAndPushesTheNextAttemptToTheLease() {
        List<Notification> created = givenPendingNotifications(1);

        OffsetDateTime now = OffsetDateTime.now();
        notificationRepository.claimBatch(UUID.randomUUID(), now, now.plusMinutes(10), 50);

        Notification claimed = notificationRepository.findById(created.getFirst().getId()).orElseThrow();
        assertThat(claimed.getAttempts()).isEqualTo(1);
        assertThat(claimed.getLastAttemptAt()).isNotNull();
        assertThat(claimed.getNextAttemptAt()).isAfter(now.plusMinutes(9));
    }

    /** Só o que está vencido entra no lote: notificação em backoff não pode ser reentregue antes da hora. */
    @Test
    void notificationsStillInBackoffAreNotClaimed() {
        notificationRepository.save(pending(OffsetDateTime.now().plusMinutes(30)));

        OffsetDateTime now = OffsetDateTime.now();
        assertThat(notificationRepository.claimBatch(UUID.randomUUID(), now, now.plusMinutes(10), 50)).isZero();
    }

    private List<Notification> givenPendingNotifications(int count) {
        return notificationRepository.saveAll(
                java.util.stream.IntStream.range(0, count)
                        .mapToObj(i -> pending(OffsetDateTime.now().minusMinutes(1)))
                        .toList());
    }

    private Notification pending(OffsetDateTime nextAttemptAt) {
        return Notification.builder()
                .tenant(unit.getTenant())
                .unit(unit)
                .channel(NotificationChannel.EMAIL)
                .type(NotificationType.SINISTRO_STATUS)
                .status(NotificationStatus.PENDENTE)
                .recipient("associado@example.com")
                .recipientName("Maria")
                .subject("Seu sinistro foi aprovado")
                .body("Seu sinistro foi analisado e aprovado.")
                .sourceType(NotificationSourceType.SINISTRO)
                .sourceId(UUID.randomUUID())
                .attempts(0)
                .nextAttemptAt(nextAttemptAt)
                .build();
    }
}
