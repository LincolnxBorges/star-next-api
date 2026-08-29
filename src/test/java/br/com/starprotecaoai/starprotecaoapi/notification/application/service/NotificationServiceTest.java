package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerNotificationPreferences;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import org.junit.jupiter.api.BeforeEach;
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
    @Mock private CustomerRepository customerRepository;

    @InjectMocks private NotificationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID contractId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    /**
     * Associado com os dois canais ligados — o cenário em que estes testes falam de outra coisa.
     * O opt-out em si tem testes próprios em {@link NotificationServiceOptOutTest}.
     */
    @BeforeEach
    void customerAllowsBothChannels() {
        when(customerRepository.findNotificationPreferences(customerId, tenantId))
                .thenReturn(Optional.of(new CustomerNotificationPreferences(
                        customerId, true, true, UUID.randomUUID())));
    }

    private void unitWithWhatsApp(boolean enabled) {
        when(contextResolver.resolve(unitId)).thenReturn(Optional.of(new NotificationContext(
                tenantId, "Operadora X", null, null, null, null,
                unitId, "Matriz", "1133334444", "contato@op.com.br",
                "Av. Central, 100 · Campinas/SP", "34.812.907/0001-55",
                enabled ? "phone-number-id" : null, "token", enabled)));
    }

    @Test
    void enqueueFailureOnEmailDoesNotSuppressWhatsApp() {
        unitWithWhatsApp(true);
        // O e-mail estoura ao ser enfileirado; o WhatsApp tem que seguir mesmo assim.
        when(outbox.enqueue(any())).thenThrow(new RuntimeException("boom no e-mail"))
                .thenReturn(Optional.empty());

        service.notifyContractStatusChange(tenantId, unitId, contractId, customerId, "Cliente",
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

        service.notifyContractStatusChange(tenantId, unitId, contractId, customerId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.EMAIL);
    }

    /**
     * A {@code dedupeKey} é o que substitui o ShedLock nos gatilhos por job: as duas máquinas da Fly
     * rodam às 04:00, montam a mesma chave, e o índice único parcial deixa passar exatamente uma linha.
     * Um sufixo por canal porque e-mail e WhatsApp são linhas independentes — sem ele, o WhatsApp
     * colidiria com o e-mail e nunca seria enfileirado.
     */
    @Test
    void billingNotificationsCarryAPerChannelDedupeKey() {
        unitWithWhatsApp(true);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());
        UUID entryId = UUID.randomUUID();

        service.notifyPaymentDueSoon(new BillingNotificationTarget(entryId, tenantId, unitId,
                "2026-0001", customerId, "Maria", "maria@example.com", "5511999998888",
                new java.math.BigDecimal("189.90"), java.time.OffsetDateTime.now()));

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox, org.mockito.Mockito.times(2)).enqueue(captor.capture());

        assertThat(captor.getAllValues()).extracting(NotificationRequest::dedupeKey)
                .containsExactly("FIN_DUE_SOON:" + entryId + ":EMAIL",
                        "FIN_DUE_SOON:" + entryId + ":WHATSAPP");
    }

    /** Enfileirou de verdade → o dispatch imediato acontece; não se espera 5 minutos pelo job. */
    @Test
    void enqueuedNotificationIsDispatchedRightAway() {
        unitWithWhatsApp(false);
        UUID notificationId = UUID.randomUUID();
        when(outbox.enqueue(any())).thenReturn(Optional.of(notificationId));

        service.notifyContractStatusChange(tenantId, unitId, contractId, customerId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        verify(dispatcher).dispatch(notificationId);
    }
}
