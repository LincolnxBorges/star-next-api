package br.com.starprotecaoai.starprotecaoapi.notification.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import org.junit.jupiter.api.Test;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

class NotificationTest {

    @Test
    void buildsWithAllFields() {
        Tenant tenant = new Tenant();
        Unit unit = new Unit();
        UUID sourceId = UUID.randomUUID();

        Notification notification = Notification.builder()
                .tenant(tenant)
                .unit(unit)
                .channel(NotificationChannel.EMAIL)
                .type(NotificationType.SINISTRO_STATUS)
                .recipient("associado@example.com")
                .recipientName("Maria")
                .subject("Seu sinistro foi aprovado")
                .body("Seu sinistro foi analisado e aprovado.")
                .payload("{\"claimNumber\":\"SIN-2026-0001\"}")
                .sourceType(NotificationSourceType.SINISTRO)
                .sourceId(sourceId)
                .build();

        assertThat(notification.getTenant()).isSameAs(tenant);
        assertThat(notification.getUnit()).isSameAs(unit);
        assertThat(notification.getChannel()).isEqualTo(NotificationChannel.EMAIL);
        assertThat(notification.getType()).isEqualTo(NotificationType.SINISTRO_STATUS);
        assertThat(notification.getRecipient()).isEqualTo("associado@example.com");
        assertThat(notification.getRecipientName()).isEqualTo("Maria");
        assertThat(notification.getSubject()).isEqualTo("Seu sinistro foi aprovado");
        assertThat(notification.getBody()).isEqualTo("Seu sinistro foi analisado e aprovado.");
        assertThat(notification.getPayload()).contains("SIN-2026-0001");
        assertThat(notification.getSourceType()).isEqualTo(NotificationSourceType.SINISTRO);
        assertThat(notification.getSourceId()).isEqualTo(sourceId);
    }

    /** Uma notificação recém-criada tem que nascer na fila, nunca já dada como enviada. */
    @Test
    void defaultsToPendenteWithZeroAttempts() {
        Notification notification = Notification.builder()
                .channel(NotificationChannel.WHATSAPP)
                .type(NotificationType.CONTRACT_WELCOME)
                .recipient("5511988887777")
                .body("Bem-vindo!")
                .sourceType(NotificationSourceType.CONTRACT)
                .sourceId(UUID.randomUUID())
                .build();

        assertThat(notification.getStatus()).isEqualTo(NotificationStatus.PENDENTE);
        assertThat(notification.getAttempts()).isZero();
        assertThat(notification.getSentAt()).isNull();
        assertThat(notification.getProviderMessageId()).isNull();
        assertThat(notification.getClaimToken()).isNull();
        assertThat(notification.getDedupeKey()).isNull();
    }

    /**
     * O template é função do tipo — dois campos que precisam concordar seriam dois campos que podem
     * discordar. E os dois tipos de cobrança dividem o mesmo template de propósito: só o tom muda.
     */
    @Test
    void typeCarriesTemplateAndAudience() {
        assertThat(NotificationType.SINISTRO_STATUS.emailTemplate()).isEqualTo("sinistro-status");
        assertThat(NotificationType.SINISTRO_STATUS.audience())
                .isEqualTo(NotificationType.Audience.CUSTOMER);
        assertThat(NotificationType.SELLER_OPPORTUNITY.audience())
                .isEqualTo(NotificationType.Audience.SELLER);
        assertThat(NotificationType.LEAD_STATUS_SELLER.audience())
                .isEqualTo(NotificationType.Audience.SELLER);
        assertThat(NotificationType.PAYMENT_DUE_SOON.emailTemplate())
                .isEqualTo(NotificationType.PAYMENT_OVERDUE.emailTemplate());
    }
}
