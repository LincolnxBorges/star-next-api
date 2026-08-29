package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** O job só agenda: reivindica um lote e delega. Não redige, não envia, não calcula backoff. */
@ExtendWith(MockitoExtension.class)
class NotificationRetryJobTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationDispatcher dispatcher;

    private NotificationRetryJob job() {
        return new NotificationRetryJob(notificationRepository, dispatcher, new NotificationConfig());
    }

    /** Nada elegível: nem sequer a segunda query roda. É o caso comum, e precisa ser barato. */
    @Test
    void doesNothingWhenNoRowWasClaimed() {
        when(notificationRepository.claimBatch(any(), any(OffsetDateTime.class), any(OffsetDateTime.class), anyInt()))
                .thenReturn(0);

        job().retryPending();

        verify(notificationRepository, never()).findByClaimToken(any());
        verifyNoInteractions(dispatcher);
    }

    @Test
    void dispatchesEveryClaimedNotification() {
        when(notificationRepository.claimBatch(any(), any(OffsetDateTime.class), any(OffsetDateTime.class), anyInt()))
                .thenReturn(3);
        when(notificationRepository.findByClaimToken(any()))
                .thenReturn(List.of(withId(), withId(), withId()));

        job().retryPending();

        verify(dispatcher, times(3)).dispatch(any());
    }

    private Notification withId() {
        Notification notification = Notification.builder().build();
        ReflectionTestUtils.setField(notification, "id", UUID.randomUUID());
        return notification;
    }
}
