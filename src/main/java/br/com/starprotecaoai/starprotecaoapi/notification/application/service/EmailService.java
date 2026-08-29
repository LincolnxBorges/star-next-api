package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import com.resend.Resend;
import com.resend.core.exception.ResendException;
import com.resend.services.emails.model.CreateEmailOptions;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Map;

@Slf4j
@Service
@ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")
@RequiredArgsConstructor
public class EmailService {

    private final Resend resend;
    private final TemplateEngine templateEngine;
    private final NotificationConfig notificationConfig;

    /**
     * Renderiza o template e entrega à Resend.
     *
     * <p><b>Propaga a exceção de propósito.</b> Até a v2 este método capturava tudo e logava — a
     * justificativa era que uma falha não podia abortar o método assíncrono e suprimir os outros
     * canais. Essa razão desapareceu: quem chama agora é o {@code NotificationDispatcher}, que isola
     * cada canal e, sobretudo, sabe <b>registrar</b> a falha numa linha {@code FALHOU} com a mensagem
     * do provedor. Engolir o erro aqui devolveria o módulo ao estado que a v2 existe para consertar:
     * a notificação sumia e ninguém conseguia responder "o aviso saiu?".
     *
     * <p>⚠️ Por isso, este método não deve ser chamado fora do dispatcher — sem a linha no banco, a
     * exceção volta a ser só um log.
     *
     * @return o id da mensagem na Resend, gravado em {@code provider_message_id} para o suporte
     *         cruzar com o painel deles.
     * @throws ResendException falha reportada pelo provedor. O dispatcher a classifica entre
     *         retentável e permanente pela mensagem/causa e registra na linha da notificação.
     */
    public String send(String to, String subject, String templateName, Map<String, Object> variables,
                       String tenantEmailFromAddress, String tenantEmailFromName) throws ResendException {
        Context context = new Context();
        context.setVariables(variables);
        String htmlContent = templateEngine.process("email/" + templateName, context);

        CreateEmailOptions params = CreateEmailOptions.builder()
                .from(resolveFrom(tenantEmailFromAddress, tenantEmailFromName))
                .to(to)
                .subject(subject)
                .html(htmlContent)
                .build();

        var response = resend.emails().send(params);
        log.info("Email sent to {} with subject: {} (id: {})", to, subject, response.getId());
        return response.getId();
    }

    /**
     * Remetente white-label: usa o e-mail configurado pelo tenant (V33) quando presente; senão cai no
     * remetente global da plataforma (NotificationConfig). Se o tenant configurou só o endereço, mantém
     * o nome global.
     *
     * <p>Função pura desde a v2: recebe os dois campos já materializados pelo
     * {@code NotificationContextResolver}, em vez de fazer um {@code tenantRepository.findById} por
     * e-mail enviado — lookup que, além de redundante, tocava o banco de dentro de uma thread
     * {@code @Async} sem transação.
     */
    String resolveFrom(String tenantEmailFromAddress, String tenantEmailFromName) {
        if (tenantEmailFromAddress != null && !tenantEmailFromAddress.isBlank()) {
            String name = (tenantEmailFromName != null && !tenantEmailFromName.isBlank())
                    ? tenantEmailFromName
                    : notificationConfig.getFromName();
            // Defesa em profundidade, no mesmo espírito de TenantService.normalizeCustomDomain:
            // o Bean Validation do DTO é o portão, mas este valor é LIDO DO BANCO e pode ter sido
            // gravado antes daquela regra existir (ou por um caminho que não passe por ela). Como
            // ele é concatenado num header de e-mail, CR/LF ou <> aqui seriam injeção de header.
            return stripHeaderUnsafe(name) + " <" + stripHeaderUnsafe(tenantEmailFromAddress) + ">";
        }
        return notificationConfig.getFromName() + " <" + notificationConfig.getFromEmail() + ">";
    }

    /** Remove o que quebraria o header {@code From}: controle (CR/LF) e os delimitadores {@code <>}. */
    private static String stripHeaderUnsafe(String value) {
        return value == null ? null : value.replaceAll("[\\p{Cntrl}<>]", "").trim();
    }
}
