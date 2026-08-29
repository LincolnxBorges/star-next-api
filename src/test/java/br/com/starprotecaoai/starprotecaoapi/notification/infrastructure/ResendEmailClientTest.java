package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;
import org.springframework.web.client.RestClient;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.content;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.headerDoesNotExist;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Contrato do POST {@code /emails} que substituiu o SDK da Resend. Ver {@link ResendEmailClient}
 * para as três razões de ter saído do SDK.
 *
 * <p><b>O tipo da exceção é o contrato com o dispatcher</b>, e é o que estes testes fixam: 4xx →
 * {@code HttpClientErrorException}, 429 → {@code TooManyRequests}, 5xx →
 * {@code HttpServerErrorException}. A outra metade — que cada um desses vira retentar ou desistir —
 * é do {@code NotificationDispatcherTest}; {@code isRetryable} é package-private de propósito e não
 * vai ser alargado só para encurtar um teste.
 */
class ResendEmailClientTest {

    private ResendEmailClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();
        client = new ResendEmailClient(builder, "https://api.resend.com", "re_test");
    }

    @Test
    void sendsTheEmailAndReturnsTheProviderMessageId() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(method(org.springframework.http.HttpMethod.POST))
                .andExpect(header("Authorization", "Bearer re_test"))
                .andExpect(header("Idempotency-Key", "11111111-1111-1111-1111-111111111111"))
                .andExpect(jsonPath("$.from").value("Operadora X <contato@op.com.br>"))
                .andExpect(jsonPath("$.to[0]").value("associado@example.com"))
                .andExpect(jsonPath("$.subject").value("Seu sinistro foi aprovado"))
                .andExpect(jsonPath("$.html").value("<p>oi</p>"))
                // Os headers de descadastro são o que faz Gmail/Outlook mostrarem o botão nativo de
                // "Cancelar inscrição" — entregabilidade, não enfeite. Se a serialização os perdesse,
                // nada quebraria em tempo de compilação e a reputação do domínio cairia em silêncio.
                .andExpect(jsonPath("$.headers['List-Unsubscribe']").value("<https://x/desc/tok>"))
                .andRespond(withSuccess("{\"id\":\"49a3999c-0ce1-4ea6-ab68-afcd6dc2e794\"}",
                        MediaType.APPLICATION_JSON));

        String id = client.send("Operadora X <contato@op.com.br>", "associado@example.com",
                "Seu sinistro foi aprovado", "<p>oi</p>",
                Map.of("List-Unsubscribe", "<https://x/desc/tok>"),
                "11111111-1111-1111-1111-111111111111");

        assertThat(id).isEqualTo("49a3999c-0ce1-4ea6-ab68-afcd6dc2e794");
        server.verify();
    }

    /** Sem destinatário com preferência de descadastro, o campo some do JSON em vez de ir vazio. */
    @Test
    void omitsHeadersAndIdempotencyKeyWhenAbsent() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andExpect(headerDoesNotExist("Idempotency-Key"))
                .andExpect(content().string(org.hamcrest.Matchers.not(
                        org.hamcrest.Matchers.containsString("\"headers\""))))
                .andRespond(withSuccess("{\"id\":\"abc\"}", MediaType.APPLICATION_JSON));

        assertThat(client.send("de@x.com", "para@x.com", "s", "<p>h</p>", Map.of(), null))
                .isEqualTo("abc");
        server.verify();
    }

    /**
     * O caso real: 403 de domínio não verificado. Duas coisas precisam valer ao mesmo tempo —
     * a exceção é a que o dispatcher classifica como <b>permanente</b>, e a <b>mensagem do provedor
     * sobrevive</b> até o texto da exceção, porque é ela que vira o {@code failure_reason} que alguém
     * vai ler no histórico. Um "403 Forbidden" seco deixaria o operador sem saber o que corrigir.
     */
    @Test
    void clientErrorCarriesTheProviderMessageAndIsClassifiedPermanent() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.FORBIDDEN)
                        .contentType(MediaType.APPLICATION_JSON)
                        .body("{\"statusCode\":403,\"message\":\"The starprotecao.com.br domain is "
                                + "not verified.\",\"name\":\"validation_error\"}"));

        assertThatThrownBy(() -> client.send("de@x.com", "para@x.com", "s", "<p>h</p>", Map.of(), "k"))
                .isInstanceOf(HttpClientErrorException.class)
                .hasMessageContaining("403")
                .hasMessageContaining("not verified");
    }

    /** 5xx é estado do provedor, e o provedor volta: backoff, não falha terminal. */
    @Test
    void serverErrorIsClassifiedRetryable() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));

        assertThatThrownBy(() -> client.send("de@x.com", "para@x.com", "s", "<p>h</p>", Map.of(), "k"))
                .isInstanceOf(HttpServerErrorException.class);
    }

    /** 429 é a exceção entre os 4xx: a Resend está pedindo para esperar, não recusando a mensagem. */
    @Test
    void rateLimitIsClassifiedRetryable() {
        server.expect(requestTo("https://api.resend.com/emails"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));

        assertThatThrownBy(() -> client.send("de@x.com", "para@x.com", "s", "<p>h</p>", Map.of(), "k"))
                .isInstanceOf(HttpClientErrorException.TooManyRequests.class);
    }
}
