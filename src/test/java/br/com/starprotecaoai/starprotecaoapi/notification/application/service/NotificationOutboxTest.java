package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.Spy;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationOutboxTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;
    @Spy private NotificationConfig notificationConfig = new NotificationConfig();
    @Spy private ObjectMapper objectMapper = new ObjectMapper();

    @InjectMocks private NotificationOutbox outbox;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        when(tenantRepository.getReferenceById(tenantId)).thenReturn(new Tenant());
        when(unitRepository.getReferenceById(unitId)).thenReturn(new Unit());
    }

    private NotificationRequest request(String dedupeKey) {
        return new NotificationRequest(tenantId, unitId, NotificationChannel.EMAIL,
                NotificationType.PAYMENT_DUE_SOON, NotificationSourceType.FINANCIAL_ENTRY,
                UUID.randomUUID(), "associado@example.com", "Maria",
                "Sua mensalidade vence em 3 dias", "Mensalidade a vencer",
                Map.of("amount", "199.90"), dedupeKey);
    }

    @Test
    void enqueuePersistsPendingNotificationWithSerializedPayload() {
        UUID persistedId = UUID.randomUUID();
        when(notificationRepository.saveAndFlush(any(Notification.class))).thenAnswer(inv -> {
            Notification n = inv.getArgument(0);
            ReflectionTestUtils.setField(n, "id", persistedId);   // o provider atribui o UUID no persist
            return n;
        });

        Optional<UUID> id = outbox.enqueue(request(null));

        ArgumentCaptor<Notification> captor = ArgumentCaptor.forClass(Notification.class);
        verify(notificationRepository).saveAndFlush(captor.capture());
        Notification saved = captor.getValue();

        assertThat(saved.getStatus()).isEqualTo(NotificationStatus.PENDENTE);
        assertThat(saved.getAttempts()).isZero();
        assertThat(saved.getNextAttemptAt()).isNotNull();
        assertThat(saved.getPayload()).contains("199.90");
        assertThat(id).contains(persistedId);
    }

    /** Idempotência dos gatilhos por job: reexecutar o job da madrugada não pode duplicar o aviso. */
    @Test
    void enqueueSkipsWhenDedupeKeyAlreadyExists() {
        when(notificationRepository.existsByDedupeKey("FIN_DUE_SOON:abc")).thenReturn(true);

        assertThat(outbox.enqueue(request("FIN_DUE_SOON:abc"))).isEmpty();
        verify(notificationRepository, never()).saveAndFlush(any());
    }

    /**
     * As duas máquinas da Fly checam {@code existsByDedupeKey} ao mesmo tempo, as duas veem "não
     * existe" e as duas tentam inserir. Quem garante é o índice único — a violação é o mecanismo
     * funcionando, e tem que virar no-op, não erro propagado.
     */
    @Test
    void enqueueTreatsUniqueIndexViolationAsNoOp() {
        when(notificationRepository.existsByDedupeKey("FIN_DUE_SOON:abc")).thenReturn(false);
        when(notificationRepository.saveAndFlush(any(Notification.class)))
                .thenThrow(new DataIntegrityViolationException("uq_notifications_dedupe_key"));

        assertThat(outbox.enqueue(request("FIN_DUE_SOON:abc"))).isEmpty();
    }

    @Test
    void backoffGrowsThreefoldFromTheBase() {
        // base 5min, fator 3: 1ª tentativa -> ~5min, 2ª -> ~15min, 3ª -> ~45min. Jitter de ±20%.
        assertThat(outbox.backoffFor(1)).isBetween(Duration.ofMinutes(4), Duration.ofMinutes(6));
        assertThat(outbox.backoffFor(2)).isBetween(Duration.ofMinutes(12), Duration.ofMinutes(18));
        assertThat(outbox.backoffFor(3)).isBetween(Duration.ofMinutes(36), Duration.ofMinutes(54));
    }

    @Test
    void markRetryReschedulesWhileAttemptsRemain() {
        Notification notification = pendingWithAttempts(2);
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        outbox.markRetry(UUID.randomUUID(), "503 Service Unavailable");

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.PENDENTE);
        assertThat(notification.getNextAttemptAt()).isAfter(OffsetDateTime.now());
        assertThat(notification.getErrorMessage()).isEqualTo("503 Service Unavailable");
        assertThat(notification.getClaimToken()).isNull();
    }

    /** Esgotadas as tentativas, a linha vira terminal — senão o job a rearrasta para sempre. */
    @Test
    void markRetryGivesUpOnceAttemptsAreExhausted() {
        Notification notification = pendingWithAttempts(4);   // maxAttempts = 4
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        outbox.markRetry(UUID.randomUUID(), "503 Service Unavailable");

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.FALHOU);
        assertThat(notification.getNextAttemptAt()).isNull();
    }

    @Test
    void markPermanentFailureIsTerminal() {
        Notification notification = pendingWithAttempts(1);
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        outbox.markPermanentFailure(UUID.randomUUID(), "Tenant sem template HSM aprovado");

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.FALHOU);
        assertThat(notification.getNextAttemptAt()).isNull();
        assertThat(notification.getErrorMessage()).contains("HSM");
    }

    @Test
    void markSentRecordsProviderIdAndStopsRetrying() {
        Notification notification = pendingWithAttempts(1);
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        outbox.markSent(UUID.randomUUID(), "resend-msg-123");

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.ENVIADO);
        assertThat(notification.getProviderMessageId()).isEqualTo("resend-msg-123");
        assertThat(notification.getSentAt()).isNotNull();
        assertThat(notification.getNextAttemptAt()).isNull();
    }

    /** Reenvio manual: zera o contador porque o operador só clica depois de corrigir a causa. */
    @Test
    void requeueResetsAttemptsAndPutsTheRowBackInTheQueue() {
        Notification notification = pendingWithAttempts(4);
        notification.setStatus(NotificationStatus.FALHOU);
        notification.setErrorMessage("Tenant sem template HSM aprovado");
        notification.setNextAttemptAt(null);
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        outbox.requeue(UUID.randomUUID());

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.PENDENTE);
        assertThat(notification.getAttempts()).isZero();
        assertThat(notification.getNextAttemptAt()).isNotNull();
        assertThat(notification.getErrorMessage()).isNull();
    }

    /** ENVIADO já foi aceito pelo provedor: reenviar duplicaria a mensagem para o associado. */
    @Test
    void requeueRefusesAnythingThatIsNotFalhou() {
        Notification notification = pendingWithAttempts(1);
        notification.setStatus(NotificationStatus.ENVIADO);
        when(notificationRepository.findById(any())).thenReturn(Optional.of(notification));

        assertThatThrownBy(() -> outbox.requeue(UUID.randomUUID()))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("FALHOU");
    }

    private Notification pendingWithAttempts(int attempts) {
        return Notification.builder()
                .channel(NotificationChannel.EMAIL)
                .type(NotificationType.SINISTRO_STATUS)
                .recipient("associado@example.com")
                .body("corpo")
                .sourceType(NotificationSourceType.SINISTRO)
                .sourceId(UUID.randomUUID())
                .attempts(attempts)
                .claimToken(UUID.randomUUID())
                .build();
    }
}
