package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerNotificationPreferences;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * A preferência do associado manda (V55).
 *
 * <p>O invariante que estes testes protegem é <b>"canal desligado não gera linha"</b>, e não "gera uma
 * linha FALHOU": uma FALHOU por opt-out inundaria o histórico com um problema que o próprio associado
 * criou de propósito e que ninguém deve tentar consertar reenviando. É o mesmo tratamento que a unidade
 * sem WhatsApp já recebia.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationServiceOptOutTest {

    @Mock private NotificationOutbox outbox;
    @Mock private NotificationDispatcher dispatcher;
    @Mock private NotificationContextResolver contextResolver;
    @Mock private CustomerRepository customerRepository;

    @InjectMocks private NotificationService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID contractId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();
    private final UUID token = UUID.randomUUID();

    private void unitWithWhatsApp(boolean enabled) {
        when(contextResolver.resolve(unitId)).thenReturn(Optional.of(new NotificationContext(
                tenantId, "Operadora X", null, null, null, null,
                unitId, "Matriz", "1133334444", "contato@op.com.br",
                "Av. Central, 100 · Campinas/SP", "34.812.907/0001-55",
                enabled ? "phone-number-id" : null, "token", enabled)));
    }

    private void customerPrefers(boolean email, boolean whatsapp) {
        when(customerRepository.findNotificationPreferences(customerId, tenantId)).thenReturn(
                Optional.of(new CustomerNotificationPreferences(customerId, email, whatsapp, token)));
    }

    private void notifyContractStatus() {
        service.notifyContractStatusChange(tenantId, unitId, contractId, customerId, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);
    }

    @Test
    void emailOptOutSuppressesTheEmailRowAndKeepsWhatsApp() {
        unitWithWhatsApp(true);
        customerPrefers(false, true);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());

        notifyContractStatus();

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.WHATSAPP);
    }

    /**
     * O default do WhatsApp é <b>desligado</b> (opt-in), então esta é a configuração da esmagadora
     * maioria dos associados — e a unidade ter o canal ligado não a atropela.
     */
    @Test
    void whatsAppWithoutOptInSuppressesTheWhatsAppRowEvenOnAnEnabledUnit() {
        unitWithWhatsApp(true);
        customerPrefers(true, false);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());

        notifyContractStatus();

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.EMAIL);
    }

    @Test
    void bothChannelsOffEnqueuesNothingAtAll() {
        unitWithWhatsApp(true);
        customerPrefers(false, false);

        notifyContractStatus();

        verifyNoInteractions(outbox, dispatcher);
    }

    /**
     * Associado soft-deleted não recebe nada. Apagar o cadastro e continuar recebendo e-mail é
     * exatamente o que vira reclamação na ANPD — e a projeção já devolve vazio por causa do
     * {@code @SQLRestriction} da entidade, então basta o service respeitar o vazio.
     */
    @Test
    void deletedCustomerIsNotNotified() {
        unitWithWhatsApp(true);
        when(customerRepository.findNotificationPreferences(customerId, tenantId)).thenReturn(Optional.empty());

        notifyContractStatus();

        verifyNoInteractions(outbox, dispatcher);
    }

    /**
     * O token viaja no payload da notificação, e não é resolvido no dispatch: o retry só tem a linha do
     * banco em mãos, e sem isto a <b>reentrega</b> sairia sem o link "Descadastrar" no rodapé.
     */
    @Test
    void emailPayloadCarriesTheUnsubscribeTokenAndWhatsAppDoesNot() {
        unitWithWhatsApp(true);
        customerPrefers(true, true);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());

        notifyContractStatus();

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox, org.mockito.Mockito.times(2)).enqueue(captor.capture());

        NotificationRequest email = captor.getAllValues().stream()
                .filter(r -> r.channel() == NotificationChannel.EMAIL).findFirst().orElseThrow();
        NotificationRequest whatsapp = captor.getAllValues().stream()
                .filter(r -> r.channel() == NotificationChannel.WHATSAPP).findFirst().orElseThrow();

        assertThat(email.vars()).containsEntry("unsubscribeToken", token.toString());
        // Serializável: o payload roda JSON de ida e volta no retry, e o rodapé é montado do lado de lá.
        assertThat(email.vars().get("unsubscribeToken")).isInstanceOf(String.class);
        assertThat(whatsapp.vars()).doesNotContainKey("unsubscribeToken");
    }

    /**
     * Defeito de quem chama (evento sem {@code customerId}) degrada para o default conservador em vez
     * de engolir o aviso: perder o e-mail de um sinistro por causa de um bug nosso é pior do que
     * enviá-lo sem o rodapé de descadastro.
     */
    @Test
    void missingCustomerIdFallsBackToEmailOnlyWithoutUnsubscribeLink() {
        unitWithWhatsApp(true);
        when(outbox.enqueue(any())).thenReturn(Optional.empty());

        service.notifyContractStatusChange(tenantId, unitId, contractId, null, "Cliente",
                "c@x.com", "5511999998888", "2026-0001", ContractStatus.ACTIVE);

        ArgumentCaptor<NotificationRequest> captor = ArgumentCaptor.forClass(NotificationRequest.class);
        verify(outbox).enqueue(captor.capture());
        assertThat(captor.getValue().channel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(captor.getValue().vars()).doesNotContainKey("unsubscribeToken");
        verify(customerRepository, never()).findNotificationPreferences(any(), any());
    }
}
