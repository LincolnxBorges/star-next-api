package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import lombok.extern.slf4j.Slf4j;
import org.springframework.web.client.RestClient;

import java.util.List;
import java.util.Map;

/**
 * Cliente HTTP da Resend — <b>um POST em {@code /emails}</b>, escrito à mão no lugar do SDK
 * {@code com.resend:resend-java}.
 *
 * <h3>Por que sair do SDK</h3>
 * <ol>
 *   <li><b>Não havia onde configurar timeout.</b> {@code BaseService} faz {@code new HttpClient()}
 *       num campo {@code final}, que por sua vez faz {@code new OkHttpClient()} puro; {@code Emails}
 *       é {@code final} e {@code Resend} só guarda a apiKey. Não existe ponto de injeção — só
 *       reflexão em campo final, inaceitável.</li>
 *   <li><b>Um {@code OkHttpClient} novo por e-mail enviado.</b> {@code Resend.emails()} devolve
 *       {@code new Emails(apiKey)} a cada chamada, e cada instância constrói o próprio cliente, com
 *       connection pool, dispatcher e threads próprios. Zero reuso de conexão, TLS handshake completo
 *       por envio. O próprio OkHttp documenta que a instância deve ser compartilhada.</li>
 *   <li><b>{@code ResendException} não expõe o status HTTP</b> — só o embute no texto
 *       ({@code "Failed to send email: 403 {...}"}), o que obrigava o {@code NotificationDispatcher}
 *       a extraí-lo por regex para decidir entre retentar e desistir.</li>
 * </ol>
 *
 * <p>Os três somem de uma vez aqui: os timeouts vêm de {@code spring.http.clients.*} pelo bean
 * {@code RestClient.Builder}, a instância é única no processo, e os erros chegam ao dispatcher como
 * {@code HttpClientErrorException}/{@code HttpServerErrorException} — que ele <b>já</b> sabia
 * classificar. Em troca, passamos a ser donos do corpo JSON de um endpoint com cinco campos.
 *
 * <p><b>Propaga a exceção de propósito</b>, como o {@code EmailService}: quem chama é o dispatcher,
 * que precisa do erro para registrar a linha {@code FALHOU} com o motivo do provedor.
 */
@Slf4j
public class ResendEmailClient {

    private final RestClient restClient;

    /**
     * @param restClientBuilder o <b>bean</b> auto-configurado, nunca {@code RestClient.builder()} —
     *                          é dele que vêm os timeouts de {@code spring.http.clients.*}.
     */
    public ResendEmailClient(RestClient.Builder restClientBuilder, String baseUrl, String apiKey) {
        this.restClient = restClientBuilder
                .baseUrl(baseUrl)
                .defaultHeader("Authorization", "Bearer " + apiKey)
                .build();
    }

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SendEmailRequest(String from, List<String> to, String subject, String html,
                            Map<String, String> headers) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SendEmailResponse(String id) {}

    /**
     * @param headers        cabeçalhos extras da mensagem — hoje o par {@code List-Unsubscribe} /
     *                       {@code List-Unsubscribe-Post}. Mapa vazio é omitido do JSON.
     * @param idempotencyKey o <b>id da notificação</b>. As até 4 tentativas de uma linha compartilham
     *                       o mesmo id, então um timeout que na verdade <i>entregou</i> não vira
     *                       e-mail duplicado na reentrega. A janela da Resend é de 24h; o backoff
     *                       máximo do módulo (5→15→45min) cabe com folga. {@code null} desliga.
     * @return o id da mensagem na Resend, gravado em {@code provider_message_id}.
     */
    public String send(String from, String to, String subject, String html,
                       Map<String, String> headers, String idempotencyKey) {
        var request = new SendEmailRequest(from, List.of(to), subject, html,
                (headers == null || headers.isEmpty()) ? null : headers);

        RestClient.RequestBodySpec spec = restClient.post().uri("/emails");
        if (idempotencyKey != null && !idempotencyKey.isBlank()) {
            // Máximo de 256 caracteres pela doc da Resend; um UUID tem 36.
            spec = spec.header("Idempotency-Key", idempotencyKey);
        }

        SendEmailResponse response = spec.body(request).retrieve().body(SendEmailResponse.class);
        String id = response != null ? response.id() : null;
        log.info("Email sent to {} with subject: {} (id: {})", to, subject, id);
        return id;
    }
}
