package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** A falha ao enfileirar um canal não pode suprimir o outro — e canal desligado não vira linha. */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Mock private NotificationOutbox outbox;
    @Mock private NotificationDispatcher dispatcher;
    @Mock private NotificationContextResolver contextResolver;

    @InjectMocks private NotificationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID contractId = UUID.randomUUID();

    private void unitWithWhatsApp(boolean enabled) {
        when(contextResolver.resolve(unitId)).thenReturn(Optional.of(new NotificationContext(
                tenantId, "Operadora X", null, null, null, null,
                unitId, "Matriz", "1133334444", "contato@op.com.br",
                enabled ? "phone-number-id" : null, "token", enabled)));
    }

    @Test
    void enqueueFailureOnEmailDoesNotSuppressWhatsApp() {
        unitWithWhatsApp(true);
        // O e-mail estoura ao ser enfileirado; o WhatsApp tem que seguir mesmo assim.
        when(outbox.enqueue(any())).thenThrow(new RuntimeException("boom no e-mail"))
                .thenReturn(Optional.empty());

        service.notifyContractStatusChange(tenantId, unitId, contractId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox, org.mockito.Mockito.times(2)).enqueue(captor.capture());

        List<NotificationChannel> channels = captor.getAllValues().stream()
                .map(NotificationRequest::channel).toList();
        assertThat(channels).containsExactly(NotificationChannel.EMAIL, NotificationChannel.WHATSAPP);
    }

    /**
     * Unidade com WhatsApp desligado não gera linha nenhuma naquele canal: canal desligado é
     * configuração, e uma FALHOU por mudança de status inundaria o histórico com um problema
     * que ninguém tem.
     */
    @Test
    void whatsAppRowIsNotCreatedWhenTheUnitHasTheChannelOff() {
        unitWithWhatsApp(false);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());

        service.notifyContractStatusChange(tenantId, unitId, contractId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.EMAIL);
    }

    /** Enfileirou de verdade → o dispatch imediato acontece; não se espera 5 minutos pelo job. */
    @Test
    void enqueuedNotificationIsDispatchedRightAway() {
        unitWithWhatsApp(false);
        UUID notificationId = UUID.randomUUID();
        when(outbox.enqueue(any())).thenReturn(Optional.of(notificationId));

        service.notifyContractStatusChange(tenantId, unitId, contractId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        verify(dispatcher).dispatch(notificationId);
    }
}
