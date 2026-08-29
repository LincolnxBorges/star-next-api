package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Um mapeamento cadastrado. Não carrega nada do {@code Tenant} — a associação é LAZY e
 * {@code open-in-view=false}; e o {@code whatsappAccessToken}, que o conversor decifra em memória,
 * não pode sair da aplicação em resposta nenhuma.
 */
public record TenantWhatsAppTemplateResponse(
        UUID id,
        NotificationType notificationType,
        String templateName,
        String languageCode,
        boolean active,
        OffsetDateTime createdAt,
        OffsetDateTime updatedAt
) {

    public static TenantWhatsAppTemplateResponse from(TenantWhatsAppTemplate template) {
        return new TenantWhatsAppTemplateResponse(
                template.getId(),
                template.getNotificationType(),
                template.getTemplateName(),
                template.getLanguageCode(),
                template.isActive(),
                template.getCreatedAt(),
                template.getUpdatedAt());
    }
}
