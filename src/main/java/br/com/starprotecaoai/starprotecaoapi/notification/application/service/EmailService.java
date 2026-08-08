package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import com.resend.Resend;
import com.resend.services.emails.model.CreateEmailOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Map;
import java.util.UUID;

@Slf4j
@Service
@ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")
@RequiredArgsConstructor
public class EmailService {

    private final Resend resend;
    private final TemplateEngine templateEngine;
    private final NotificationConfig notificationConfig;
    private final TenantRepository tenantRepository;

    public void send(UUID tenantId, String to, String subject, String templateName, Map<String, Object> variables) {
        try {
            Context context = new Context();
            context.setVariables(variables);
            String htmlContent = templateEngine.process("email/" + templateName, context);

            CreateEmailOptions params = CreateEmailOptions.builder()
                    .from(resolveFrom(tenantId))
                    .to(to)
                    .subject(subject)
                    .html(htmlContent)
                    .build();

            var response = resend.emails().send(params);
            log.info("Email sent to {} with subject: {} (id: {})", to, subject, response.getId());
        } catch (Exception e) {
            // Captura ampla (não só ResendException): erro de template/builder não pode abortar o método
            // assíncrono e suprimir os outros canais de notificação.
            log.error("Failed to send email to {}: {}", to, e.getMessage());
        }
    }

    /**
     * Remetente white-label: usa o e-mail configurado pelo tenant (V33) quando presente; senão cai no
     * remetente global da plataforma (NotificationConfig). Se o tenant configurou só o endereço, mantém
     * o nome global.
     */
    String resolveFrom(UUID tenantId) {
        if (tenantId != null) {
            Tenant tenant = tenantRepository.findById(tenantId).orElse(null);
            if (tenant != null && tenant.getEmailFromAddress() != null && !tenant.getEmailFromAddress().isBlank()) {
                String name = (tenant.getEmailFromName() != null && !tenant.getEmailFromName().isBlank())
                        ? tenant.getEmailFromName()
                        : notificationConfig.getFromName();
                // Defesa em profundidade, no mesmo espírito de TenantService.normalizeCustomDomain:
                // o Bean Validation do DTO é o portão, mas este valor é LIDO DO BANCO e pode ter sido
                // gravado antes daquela regra existir (ou por um caminho que não passe por ela). Como
                // ele é concatenado num header de e-mail, CR/LF ou <> aqui seriam injeção de header.
                return stripHeaderUnsafe(name) + " <" + stripHeaderUnsafe(tenant.getEmailFromAddress()) + ">";
            }
        }
        return notificationConfig.getFromName() + " <" + notificationConfig.getFromEmail() + ">";
    }

    /** Remove o que quebraria o header {@code From}: controle (CR/LF) e os delimitadores {@code <>}. */
    private static String stripHeaderUnsafe(String value) {
        return value == null ? null : value.replaceAll("[\\p{Cntrl}<>]", "").trim();
    }
}
