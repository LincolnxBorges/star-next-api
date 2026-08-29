package br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.springframework.test.web.client.ExpectedCount.once;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.header;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.method;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.queryParam;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestToUriTemplate;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withSuccess;

/**
 * Contrato de {@code GET /{waba-id}/message_templates} — a leitura que o cadastro de templates HSM usa
 * para recusar, na hora, um nome que não existe ou não está aprovado na WABA do tenant.
 *
 * <p>Dois invariantes aqui não são detalhe de implementação:
 * <ul>
 *   <li><b>A paginação usa {@code cursors.after}, não a URL absoluta de {@code paging.next}.</b> URL
 *       absoluta ignora o {@code baseUrl}, furando o override de ambiente — e este teste só passa
 *       porque a segunda página é pedida no host configurado.</li>
 *   <li><b>4xx sobe como {@code HttpClientErrorException}</b>, sem virar {@code ExternalApiException}:
 *       token inválido é configuração do tenant (400 lá em cima), não indisponibilidade da Meta (502).</li>
 * </ul>
 */
class WhatsAppCloudApiClientTemplatesTest {

    private static final String BASE = "https://graph.test";
    private static final String WABA = "waba-123";
    private static final String TOKEN = "EAAtoken";

    private WhatsAppCloudApiClient client;
    private MockRestServiceServer server;

    @BeforeEach
    void setUp() {
        RestClient.Builder builder = RestClient.builder();
        server = MockRestServiceServer.bindTo(builder).build();

        var config = new WhatsAppFlowsConfig();
        config.setGraphApiBaseUrl(BASE);
        config.setGraphApiVersion("v20.0");
        client = new WhatsAppCloudApiClient(config, builder);
    }

    private static String umaPagina(String cursorAfter) {
        String paging = cursorAfter == null
                ? "\"paging\":{\"cursors\":{\"before\":\"b\"}}"
                : "\"paging\":{\"cursors\":{\"before\":\"b\",\"after\":\"" + cursorAfter + "\"},"
                        + "\"next\":\"https://evil.example.com/roubado\"}";
        return """
                {"data":[{"id":"1","name":"aviso_sinistro","language":"pt_BR","status":"APPROVED",
                "category":"UTILITY","components":[{"type":"BODY","text":"Oi {{1}}, {{2}}",
                "example":{"body_text":[["Maria","ok"]]}}]}],""" + paging + "}";
    }

    @Test
    void montaAUriComVersaoWabaFieldsELimitEmandaOTokenNoHeader() {
        server.expect(requestToUriTemplate(BASE + "/v20.0/{wabaId}/message_templates?fields={f}&limit={l}",
                        WABA, "name,language,status,category,components", 100))
                .andExpect(method(HttpMethod.GET))
                .andExpect(header("Authorization", "Bearer " + TOKEN))
                .andRespond(withSuccess(umaPagina(null), MediaType.APPLICATION_JSON));

        var templates = client.listMessageTemplates(WABA, TOKEN);

        assertThat(templates).hasSize(1);
        assertThat(templates.getFirst().name()).isEqualTo("aviso_sinistro");
        assertThat(templates.getFirst().status()).isEqualTo("APPROVED");
        assertThat(templates.getFirst().components().getFirst().type()).isEqualTo("BODY");
        assertThat(templates.getFirst().components().getFirst().example().bodyText())
                .containsExactly(java.util.List.of("Maria", "ok"));
        server.verify();
    }

    /**
     * O JSON da primeira página traz {@code paging.next} apontando para outro host. Se o cliente o
     * seguisse, o {@code MockRestServiceServer} — montado sobre {@code graph.test} — não casaria a
     * segunda requisição, e em produção falaríamos com um endereço ditado pela resposta de terceiro.
     */
    @Test
    void paginaPeloCursorAfterEignoraAUrlAbsolutaDePagingNext() {
        server.expect(once(), requestTo(org.hamcrest.Matchers.startsWith(BASE + "/v20.0/" + WABA)))
                .andRespond(withSuccess(umaPagina("CURSOR2"), MediaType.APPLICATION_JSON));
        server.expect(once(), requestTo(org.hamcrest.Matchers.containsString("after=CURSOR2")))
                .andExpect(queryParam("after", "CURSOR2"))
                .andRespond(withSuccess(umaPagina(null), MediaType.APPLICATION_JSON));

        assertThat(client.listMessageTemplates(WABA, TOKEN)).hasSize(2);
        server.verify();
    }

    @Test
    void paraQuandoOCursorSomeOuOdataVemVazio() {
        server.expect(once(), requestTo(org.hamcrest.Matchers.startsWith(BASE)))
                .andRespond(withSuccess("{\"data\":[],\"paging\":{\"cursors\":{\"after\":\"X\"}}}",
                        MediaType.APPLICATION_JSON));

        assertThat(client.listMessageTemplates(WABA, TOKEN)).isEmpty();
        server.verify();
    }

    @Test
    void ignoraCamposDesconhecidosDoJsonDaMeta() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE)))
                .andRespond(withSuccess("""
                        {"data":[{"id":"1","name":"x","language":"pt_BR","status":"APPROVED",
                        "category":"UTILITY","campo_novo_da_meta":123,
                        "components":[{"type":"BODY","text":"oi","coisa_nova":true}]}],
                        "summary":{"total_count":1}}""", MediaType.APPLICATION_JSON));

        assertThat(client.listMessageTemplates(WABA, TOKEN)).hasSize(1);
    }

    @Test
    void erro5xxDaMetaViraExternalApiException() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE)))
                .andRespond(withStatus(HttpStatus.BAD_GATEWAY));

        assertThatThrownBy(() -> client.listMessageTemplates(WABA, TOKEN))
                .isInstanceOf(ExternalApiException.class)
                .hasMessageContaining("templates da WABA");
    }

    /**
     * Token expirado é 401 e <b>não</b> pode virar {@code ExternalApiException}: quem chama precisa
     * distinguir "arrume a credencial" (400) de "a Meta caiu" (502).
     */
    @Test
    void erro401DaMetaSobeComoHttpClientErrorException() {
        server.expect(requestTo(org.hamcrest.Matchers.startsWith(BASE)))
                .andRespond(withStatus(HttpStatus.UNAUTHORIZED));

        assertThatThrownBy(() -> client.listMessageTemplates(WABA, TOKEN))
                .isInstanceOf(HttpClientErrorException.class)
                .isNotInstanceOf(ExternalApiException.class);
    }
}
