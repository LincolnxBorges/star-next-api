package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.NotificationRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.PermanentSendException;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.TenantWhatsAppSender;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.resend.core.exception.ResendException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.http.HttpStatus;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.ResourceAccessException;

import java.io.IOException;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.contains;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** O dispatcher traduz desfecho de I/O em transição de estado — e nunca deixa a falha sem registro. */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class NotificationDispatcherTest {

    @Mock private NotificationRepository notificationRepository;
    @Mock private NotificationContextResolver contextResolver;
    @Mock private NotificationOutbox outbox;
    @Mock private EmailService emailService;
    @Mock private TenantWhatsAppSender whatsAppSender;

    private NotificationDispatcher dispatcher;
    private final NotificationConfig notificationConfig = new NotificationConfig();

    private final UUID notificationId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        dispatcher = new NotificationDispatcher(notificationRepository, contextResolver, outbox,
                Optional.of(emailService), whatsAppSender, new ObjectMapper(), notificationConfig);

        Unit unit = new Unit();
        ReflectionTestUtils.setField(unit, "id", unitId);
        Notification notification = Notification.builder()
                .unit(unit)
                .channel(NotificationChannel.EMAIL)
                .type(NotificationType.SINISTRO_STATUS)
                .recipient("associado@example.com")
                .recipientName("Maria")
                .subject("Seu sinistro foi aprovado")
                .body("Seu sinistro foi analisado e aprovado.")
                .payload("{\"claimNumber\":\"SIN-2026-0001\"}")
                .sourceType(NotificationSourceType.SINISTRO)
                .sourceId(UUID.randomUUID())
                .build();
        ReflectionTestUtils.setField(notification, "id", notificationId);

        when(notificationRepository.findById(notificationId)).thenReturn(Optional.of(notification));
        when(contextResolver.resolve(unitId)).thenReturn(Optional.of(new NotificationContext(
                UUID.randomUUID(), "Operadora X", null, "#1a237e", "contato@op.com.br", "Operadora X",
                unitId, "Matriz", "1133334444", "contato@op.com.br",
                "Av. Central, 100 · Campinas/SP", "34.812.907/0001-55", null, null, false)));
    }

    @Test
    void successMarksSentWithTheProviderMessageId() throws Exception {
        when(emailService.send(anyString(), anyString(), anyString(), any(), any(), any(), any()))
                .thenReturn("resend-msg-123");

        dispatcher.dispatch(notificationId);

        verify(outbox).markSent(notificationId, "resend-msg-123");
    }

    /** O branding é aplicado no dispatch, não no enqueue: o retry pega a configuração corrigida. */
    @Test
    void appliesTenantBrandingAndTheTriggerVariablesToTheTemplate() throws Exception {
        dispatcher.dispatch(notificationId);

        @SuppressWarnings("unchecked")
        var captor = org.mockito.ArgumentCaptor.forClass(Map.class);
        verify(emailService).send(eq("associado@example.com"), eq("Seu sinistro foi aprovado"),
                eq("sinistro-status"), captor.capture(), eq("contato@op.com.br"), eq("Operadora X"),
                any());

        assertThat(captor.getValue())
                .containsEntry("claimNumber", "SIN-2026-0001")
                .containsEntry("brandName", "Operadora X")
                .containsEntry("unitPhone", "1133334444");
    }

    @Test
    void serverErrorIsRetried() throws Exception {
        when(emailService.send(anyString(), anyString(), anyString(), any(), any(), any(), any()))
                .thenThrow(HttpServerErrorException.create(HttpStatus.SERVICE_UNAVAILABLE,
                        "Service Unavailable", null, null, null));

        dispatcher.dispatch(notificationId);

        verify(outbox).markRetry(eq(notificationId), contains("503"));
    }

    @Test
    void clientErrorIsPermanent() throws Exception {
        when(emailService.send(anyString(), anyString(), anyString(), any(), any(), any(), any()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.BAD_REQUEST,
                        "Bad Request", null, null, null));

        dispatcher.dispatch(notificationId);

        verify(outbox).markPermanentFailure(eq(notificationId), contains("400"));
    }

    /** 429 é o único 4xx retentável: é o provedor pedindo para esperar, não recusando a requisição. */
    @Test
    void tooManyRequestsIsRetriedEvenBeingA4xx() {
        assertThat(NotificationDispatcher.isRetryable(
                HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests", null, null, null)))
                .isTrue();
        assertThat(NotificationDispatcher.isRetryable(new ResourceAccessException("timeout"))).isTrue();
        assertThat(NotificationDispatcher.isRetryable(new IOException("conn reset"))).isTrue();
        assertThat(NotificationDispatcher.isRetryable(new PermanentSendException("sem template HSM"))).isFalse();
        // Causa aninhada: o que importa é a natureza do erro, não a camada que o embrulhou.
        assertThat(NotificationDispatcher.isRetryable(
                new RuntimeException("wrapper", new PermanentSendException("sem template")))).isFalse();
    }

    /**
     * O caso que apareceu no primeiro envio real: 403 de domínio não verificado na Resend.
     *
     * <p>Sem entender o status embutido na mensagem da {@code ResendException}, isto caía no default
     * "desconhecido é transitório" e queimava as 4 tentativas ao longo de uma hora — com o log
     * dizendo "falha transitória" o tempo todo — para chegar exatamente ao mesmo lugar.
     */
    @Test
    void resendClientErrorIsPermanent() throws Exception {
        when(emailService.send(anyString(), anyString(), anyString(), any(), any(), any(), any()))
                .thenThrow(new ResendException("Failed to send email: 403 {\"statusCode\":403,"
                        + "\"message\":\"The starprotecao.com.br domain is not verified.\","
                        + "\"name\":\"validation_error\"}"));

        dispatcher.dispatch(notificationId);

        verify(outbox).markPermanentFailure(eq(notificationId), contains("not verified"));
        verify(outbox, org.mockito.Mockito.never()).markRetry(any(), any());
    }

    @Test
    void resendServerErrorAndRateLimitAreRetried() {
        assertThat(NotificationDispatcher.isRetryable(
                new ResendException("Failed to send email: 503 {}"))).isTrue();
        assertThat(NotificationDispatcher.isRetryable(
                new ResendException("Failed to send email: 429 {}"))).isTrue();
        assertThat(NotificationDispatcher.isRetryable(
                new ResendException("Failed to send email: 422 {}"))).isFalse();
        assertThat(NotificationDispatcher.isRetryable(
                new ResendException("Failed to send email: 401 {}"))).isFalse();
    }

    /**
     * Se o SDK mudar o formato da mensagem, o parsing devolve vazio e o comportamento volta ao default
     * transitório — degradar para o anterior é melhor que classificar errado com confiança.
     */
    @Test
    void resendErrorWithoutAParseableStatusFallsBackToRetryable() {
        assertThat(NotificationDispatcher.resendStatus("mensagem sem status")).isEmpty();
        assertThat(NotificationDispatcher.isRetryable(
                new ResendException("connection reset"))).isTrue();
    }

    /** Unidade apagada entre o enqueue e o envio: retentar não a traz de volta. */
    @Test
    void missingContextIsAPermanentFailure() {
        when(contextResolver.resolve(unitId)).thenReturn(Optional.empty());

        dispatcher.dispatch(notificationId);

        verify(outbox).markPermanentFailure(eq(notificationId), contains("não encontrada"));
    }
}
