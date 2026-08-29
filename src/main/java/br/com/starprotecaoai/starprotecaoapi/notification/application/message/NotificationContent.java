package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import java.util.Map;

/**
 * A redação de uma notificação, pronta para virar linha no banco.
 *
 * <p>Separar isto do {@code NotificationService} é o que impede aquele service de voltar a ser
 * god-service: aqui mora <b>o que se diz</b>, lá mora <b>quando se diz</b>.
 *
 * @param subject assunto do e-mail. {@code null} quando o gatilho é só de WhatsApp.
 * @param body    texto do WhatsApp e, ao mesmo tempo, o resumo legível que o histórico mostra.
 * @param vars    variáveis do template Thymeleaf, sem o branding (que entra no dispatch).
 */
public record NotificationContent(String subject, String body, Map<String, Object> vars) {}
