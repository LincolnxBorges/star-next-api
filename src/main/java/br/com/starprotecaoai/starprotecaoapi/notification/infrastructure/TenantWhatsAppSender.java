package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.Notification;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.TenantWhatsAppTemplateRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Envio de notificação por WhatsApp pela <b>Cloud API oficial</b>, com credencial do próprio tenant.
 *
 * <p>Substitui o {@code WhatsAppClient} do módulo (intermediário estilo Evolution API, credencial
 * <b>global</b>) — que, além de nunca ter enviado nada em nenhum ambiente ({@code app.whatsapp.api-url}
 * sempre vazio), furava o isolamento multi-tenant ao usar um token único para todas as operadoras.
 *
 * <h3>A verdade sobre a janela de 24h</h3>
 * A Meta só aceita {@code type: "text"} para um número que enviou mensagem ao negócio nas últimas 24h;
 * fora disso a chamada é <b>rejeitada</b> (erro 131047), não entregue em silêncio. Logo, texto livre
 * <b>nunca</b> é tentado aqui: tentar seria queimar a reputação do número por nada. O caminho que
 * efetivamente entrega é o template HSM aprovado, e é o único que esta classe usa.
 *
 * <p>Consequência honesta: enquanto o tenant não aprovar seus templates, o histórico mostrará
 * {@code WHATSAPP/FALHOU} com o motivo explícito. Isso é observabilidade, não regressão — antes o
 * envio simplesmente não acontecia e ninguém ficava sabendo.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class TenantWhatsAppSender {

    private final TenantWhatsAppTemplateRepository templateRepository;
    private final WhatsAppCloudApiClient cloudApiClient;

    /**
     * @return o id da mensagem na Meta, para {@code provider_message_id}.
     * @throws PermanentSendException telefone não normalizável, unidade sem {@code phoneNumberId} ou
     *                                tenant sem template HSM aprovado para o tipo.
     */
    public String send(Notification notification, NotificationContext context) {
        if (context.whatsappPhoneNumberId() == null || context.whatsappPhoneNumberId().isBlank()
                || context.whatsappAccessToken() == null || context.whatsappAccessToken().isBlank()) {
            throw new PermanentSendException(
                    "Unidade sem phoneNumberId ou tenant sem accessToken da Cloud API configurados.");
        }

        String toPhone = PhoneNumbers.toE164Br(notification.getRecipient())
                .orElseThrow(() -> new PermanentSendException(
                        "Telefone '" + notification.getRecipient() + "' não é um número brasileiro válido (E.164)."));

        Optional<TenantWhatsAppTemplate> template = templateRepository
                .findByTenantIdAndNotificationTypeAndActiveTrue(context.tenantId(), notification.getType());

        if (template.isEmpty()) {
            // Mensagem explícita de propósito: quem abrir o histórico precisa saber exatamente o que
            // fazer (aprovar o template na WABA), não ficar adivinhando por que "o WhatsApp não vai".
            throw new PermanentSendException(String.format(
                    "Tenant sem template HSM aprovado para %s; fora da janela de 24h a Meta rejeita "
                            + "texto livre (erro 131047).", notification.getType()));
        }

        TenantWhatsAppTemplate hsm = template.get();
        return cloudApiClient.sendTemplateMessage(
                context.whatsappPhoneNumberId(),
                context.whatsappAccessToken(),
                toPhone,
                hsm.getTemplateName(),
                hsm.getLanguageCode(),
                bodyParams(notification, context));
    }

    /**
     * Parâmetros posicionais do corpo do template.
     *
     * <p>Convenção da plataforma, documentada no onboarding: {@code {{1}}} = nome do destinatário,
     * {@code {{2}}} = a mensagem do gatilho. Manter isto fixo é o que permite ao tenant aprovar um
     * template por tipo sem que a plataforma precise saber o texto dele.
     */
    private List<String> bodyParams(Notification notification, NotificationContext context) {
        String name = notification.getRecipientName() != null ? notification.getRecipientName() : "";
        return List.of(name, notification.getBody() != null ? notification.getBody() : context.tenantName());
    }
}
