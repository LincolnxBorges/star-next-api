package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.ResendEmailClient;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Map;

@Service
@ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")
@RequiredArgsConstructor
public class EmailService {

    private final ResendEmailClient resendEmailClient;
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
     * @param unsubscribeUrl URL de descadastro do destinatário, ou {@code null} quando não há uma —
     *                       destinatário interno, notificação anterior à V55, ou instância sem
     *                       {@code public-base-url}. Ver {@link #unsubscribeHeaders(String)}.
     * @param idempotencyKey o id da notificação, repassado à Resend para que a reentrega de uma linha
     *                       que já havia sido entregue (timeout depois do envio) não vire um segundo
     *                       e-mail. Ver {@link ResendEmailClient#send}.
     * @return o id da mensagem na Resend, gravado em {@code provider_message_id} para o suporte
     *         cruzar com o painel deles.
     * @throws org.springframework.web.client.RestClientException falha reportada pelo provedor
     *         (4xx/5xx) ou de rede. O dispatcher a classifica entre retentável e permanente pelo
     *         status HTTP e registra na linha da notificação.
     */
    public String send(String to, String subject, String templateName, Map<String, Object> variables,
                       String tenantEmailFromAddress, String tenantEmailFromName,
                       String unsubscribeUrl, String idempotencyKey) {
        Context context = new Context();
        context.setVariables(variables);
        String htmlContent = templateEngine.process("email/" + templateName, context);

        return resendEmailClient.send(
                resolveFrom(tenantEmailFromAddress, tenantEmailFromName),
                to,
                subject,
                htmlContent,
                unsubscribeHeaders(unsubscribeUrl),
                idempotencyKey);
    }

    /**
     * Os headers {@code List-Unsubscribe} e {@code List-Unsubscribe-Post} (RFC 2369 / RFC 8058).
     *
     * <p>São o que faz Gmail e Outlook mostrarem o botão nativo de "Cancelar inscrição" no topo da
     * mensagem. Não é enfeite: <b>é entregabilidade</b>. Gmail e Yahoo exigem descadastro em um clique
     * de quem envia volume, e o remetente que não o oferece colhe marcação de spam no lugar — que é o
     * sinal que de fato derruba a reputação do domínio da operadora.
     *
     * <p>O par com {@code One-Click} é intencional: ele diz ao cliente de e-mail para fazer um
     * <b>POST</b>, que é exatamente o método que o endpoint usa para efetivar. O GET daquela mesma URL
     * só mostra a página de confirmação — é o que impede um scanner corporativo, que pré-carrega todo
     * link, de descadastrar a pessoa sozinho.
     *
     * @return mapa vazio quando não há URL. {@code List-Unsubscribe} apontando para lugar nenhum é
     *         pior que a ausência do header: o cliente de e-mail mostra o botão e ele falha.
     */
    static Map<String, String> unsubscribeHeaders(String unsubscribeUrl) {
        if (unsubscribeUrl == null || unsubscribeUrl.isBlank()) {
            return Map.of();
        }
        return Map.of(
                "List-Unsubscribe", "<" + unsubscribeUrl.trim() + ">",
                "List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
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
