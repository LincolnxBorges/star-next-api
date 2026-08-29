package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.Pattern;
import jakarta.validation.constraints.Size;

/**
 * Corpo do mapeamento {@code NotificationType → template HSM}. O tipo vem do path — é a chave natural
 * da linha (UNIQUE {@code (tenant_id, notification_type)}), não um campo do corpo.
 *
 * @param templateName nome exatamente como aprovado no Business Manager do tenant. O padrão da Meta é
 *                     {@code [a-z0-9_]}; o {@code @Pattern} aceita maiúscula só para o service poder
 *                     normalizar e devolver um erro compreensível em vez de "não bate o padrão".
 * @param languageCode {@code pt_BR} quando omitido. A aprovação na Meta é por par nome+idioma.
 * @param active       {@code true} quando omitido. Desligar não apaga: template reprovado precisa
 *                     poder sair do ar sem que se perca o registro de qual nome estava mapeado.
 */
public record TenantWhatsAppTemplateRequest(

        @NotBlank(message = "templateName é obrigatório")
        @Size(max = 120, message = "templateName deve ter no máximo 120 caracteres")
        @Pattern(regexp = "^[A-Za-z0-9_]+$",
                message = "templateName aceita apenas letras, números e underscore, como na Meta")
        String templateName,

        @Size(max = 10, message = "languageCode deve ter no máximo 10 caracteres")
        @Pattern(regexp = "^[a-z]{2}(_[A-Z]{2})?$",
                message = "languageCode deve seguir o formato da Meta, como pt_BR ou en")
        String languageCode,

        Boolean active
) {
}
