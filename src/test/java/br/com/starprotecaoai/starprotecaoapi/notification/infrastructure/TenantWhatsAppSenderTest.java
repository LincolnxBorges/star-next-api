package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.TenantWhatsAppTemplateRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantWhatsAppSenderTest {

    @Mock private TenantWhatsAppTemplateRepository templateRepository;
    @Mock private WhatsAppCloudApiClient cloudApiClient;
    @InjectMocks private TenantWhatsAppSender sender;

    private final UUID tenantId = UUID.randomUUID();

    private NotificationContext context(String phoneNumberId, String accessToken) {
        return new NotificationContext(tenantId, "Operadora X", null, null, null, null,
                UUID.randomUUID(), "Matriz", null, null, null, null, phoneNumberId, accessToken, true);
    }

    private Notification notification(String recipient) {
        return Notification.builder()
                .channel(NotificationChannel.WHATSAPP)
                .type(NotificationType.SINISTRO_STATUS)
                .recipient(recipient)
                .recipientName("Maria")
                .body("Seu sinistro foi aprovado.")
                .sourceType(NotificationSourceType.SINISTRO)
                .sourceId(UUID.randomUUID())
                .build();
    }

    @Test
    void sendsTheApprovedHsmTemplateWhenTheTenantHasOne() {
        when(templateRepository.findByTenantIdAndNotificationTypeAndActiveTrue(tenantId, NotificationType.SINISTRO_STATUS))
                .thenReturn(Optional.of(TenantWhatsAppTemplate.builder()
                        .templateName("sinistro_status_v1").languageCode("pt_BR").build()));
        when(cloudApiClient.sendTemplateMessage(anyString(), anyString(), anyString(), anyString(), anyString(), any()))
                .thenReturn("wamid.123");

        String messageId = sender.send(notification("(11) 98888-7777"), context("pnid", "token"));

        assertThat(messageId).isEqualTo("wamid.123");
        verify(cloudApiClient).sendTemplateMessage(eq("pnid"), eq("token"), eq("5511988887777"),
                eq("sinistro_status_v1"), eq("pt_BR"), eq(List.of("Maria", "Seu sinistro foi aprovado.")));
    }

    /**
     * Sem template aprovado a Meta rejeita texto livre fora da janela de 24h (erro 131047). Falhar
     * aqui, com a mensagem explicando isso, é melhor do que tentar e queimar reputação do número.
     */
    @Test
    void failsPermanentlyWithAnExplicitMessageWhenTheTenantHasNoHsmTemplate() {
        when(templateRepository.findByTenantIdAndNotificationTypeAndActiveTrue(any(), any()))
                .thenReturn(Optional.empty());

        assertThatThrownBy(() -> sender.send(notification("11988887777"), context("pnid", "token")))
                .isInstanceOf(PermanentSendException.class)
                .hasMessageContaining("template HSM")
                .hasMessageContaining("131047");

        verifyNoInteractions(cloudApiClient);
    }

    @Test
    void failsPermanentlyWhenTheUnitHasNoCloudApiCredentials() {
        assertThatThrownBy(() -> sender.send(notification("11988887777"), context(null, "token")))
                .isInstanceOf(PermanentSendException.class)
                .hasMessageContaining("phoneNumberId");

        verifyNoInteractions(cloudApiClient, templateRepository);
    }

    @Test
    void failsPermanentlyWhenThePhoneCannotBeNormalized() {
        assertThatThrownBy(() -> sender.send(notification("123"), context("pnid", "token")))
                .isInstanceOf(PermanentSendException.class)
                .hasMessageContaining("E.164");

        verifyNoInteractions(cloudApiClient);
    }
}
