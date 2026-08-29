package br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * Cliente para a Meta WhatsApp Cloud API (Graph API).
 *
 * Diferente do WhatsAppClient existente (que usa intermediário), este cliente
 * chama a API oficial da Meta diretamente. As credenciais (phoneNumberId,
 * accessToken) variam por tenant/unit e são passadas por chamada.
 */
@Slf4j
@Component
public class WhatsAppCloudApiClient {

    private final RestClient restClient;
    private final String apiVersion;

    /**
     * @param restClientBuilder o <b>bean</b> auto-configurado, nunca {@code RestClient.builder()}.
     *                          É o que traz os timeouts de {@code spring.http.clients.*}: o método
     *                          estático monta a própria fábrica e ignora aquelas propriedades, e a
     *                          fábrica default espera a resposta da Meta <b>para sempre</b>. Este
     *                          cliente é chamado de dentro do {@code NotificationRetryJob}, na thread
     *                          do scheduler — uma chamada pendurada aqui prendia a thread e o lote
     *                          inteiro junto. O bean é prototype-scoped: mutá-lo é seguro.
     */
    public WhatsAppCloudApiClient(WhatsAppFlowsConfig config, RestClient.Builder restClientBuilder) {
        this.restClient = restClientBuilder
                .baseUrl(config.getGraphApiBaseUrl() != null && !config.getGraphApiBaseUrl().isBlank()
                        ? config.getGraphApiBaseUrl()
                        : "https://graph.facebook.com")
                .build();
        this.apiVersion = config.getGraphApiVersion() != null && !config.getGraphApiVersion().isBlank()
                ? config.getGraphApiVersion()
                : "v20.0";
    }

    /**
     * Campos pedidos à Meta na listagem de templates.
     *
     * <p>Note o que <b>não</b> está aqui: {@code parameter_format}. É campo recente, e pedir campo
     * inexistente na versão pinada faz a Graph responder erro 100 e <b>reprovar a chamada inteira</b> —
     * não é degradação, é falha. Parâmetro nomeado é detectado pelo próprio token ({@code {{nome}}} em
     * vez de {@code {{1}}}), que é version-proof.
     */
    private static final String CAMPOS_TEMPLATE = "name,language,status,category,components";

    private static final int TAMANHO_PAGINA_TEMPLATES = 100;

    /**
     * Teto de páginas. Um {@code after} que se repetisse deixaria o laço girando <b>na thread do
     * Tomcat</b> — este endpoint roda no request do painel, não no scheduler — gastando o orçamento de
     * {@code spring.http.clients.*} a cada volta. 20 × 100 cobre qualquer WABA real com folga.
     */
    private static final int MAX_PAGINAS_TEMPLATES = 20;

    // --- Payloads de request ---

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SendFlowMessagePayload(
            @JsonProperty("messaging_product") String messagingProduct,
            @JsonProperty("recipient_type") String recipientType,
            String to,
            String type,
            InteractivePayload interactive
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record InteractivePayload(String type, BodyPayload body, ActionPayload action) {}

    record BodyPayload(String text) {}

    record ActionPayload(String name, FlowParameters parameters) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record FlowParameters(
            @JsonProperty("flow_message_version") String flowMessageVersion,
            @JsonProperty("flow_id") String flowId,
            @JsonProperty("flow_cta") String flowCta,
            @JsonProperty("flow_token") String flowToken,
            String mode,
            @JsonProperty("flow_action") String flowAction,
            @JsonProperty("flow_action_payload") FlowActionPayload flowActionPayload
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record FlowActionPayload(String screen, Map<String, Object> data) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SendTextMessagePayload(
            @JsonProperty("messaging_product") String messagingProduct,
            @JsonProperty("recipient_type") String recipientType,
            String to,
            String type,
            TextBody text
    ) {}

    record TextBody(String body) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record SendTemplateMessagePayload(
            @JsonProperty("messaging_product") String messagingProduct,
            @JsonProperty("recipient_type") String recipientType,
            String to,
            String type,
            TemplatePayload template
    ) {}

    @JsonInclude(JsonInclude.Include.NON_NULL)
    record TemplatePayload(String name, TemplateLanguage language, List<TemplateComponent> components) {}

    record TemplateLanguage(String code) {}

    record TemplateComponent(String type, List<TemplateParameter> parameters) {}

    record TemplateParameter(String type, String text) {}

    record CreateFlowRequest(String name, List<String> categories) {}

    // --- Payloads de response ---

    @JsonIgnoreProperties(ignoreUnknown = true)
    record SendMessageResponse(List<MessageResult> messages) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MessageResult(String id) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record CreateFlowResponse(String id) {}

    /**
     * Um template de mensagem como a Meta o devolve em {@code GET /{waba-id}/message_templates}.
     *
     * <p>Público de propósito: é o contrato que o cadastro de templates HSM valida antes de gravar o
     * mapeamento — nome errado descoberto aqui é um 400 na hora, e não um {@code WHATSAPP/FALHOU}
     * dias depois, num envio real que ninguém está olhando.
     *
     * <p>{@code status} é enum de string da Meta: {@code APPROVED}, {@code PENDING}, {@code REJECTED},
     * {@code PAUSED}, {@code DISABLED}, {@code IN_APPEAL}, {@code PENDING_DELETION},
     * {@code LIMIT_EXCEEDED}. Compare sempre contra {@code APPROVED}, nunca contra "≠ REJECTED".
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record MessageTemplate(
            String id,
            String name,
            String language,
            String status,
            String category,
            List<TemplateComponentDefinition> components
    ) {}

    /**
     * Um componente na <b>definição</b> do template (HEADER/BODY/FOOTER/BUTTONS).
     *
     * <p>⚠️ Aqui o {@code type} vem <b>MAIÚSCULO</b> ({@code "BODY"}), ao contrário do envio, que usa
     * minúsculo ({@code "body"}, como em {@link TemplateComponent}). Comparar com
     * {@code equals("body")} faria todo template parecer "sem corpo".
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TemplateComponentDefinition(
            String type,
            String format,
            String text,
            List<TemplateButtonDefinition> buttons,
            TemplateExample example
    ) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TemplateButtonDefinition(String type, String text, String url) {}

    /**
     * Exemplos que a Meta guarda junto da definição. {@code body_text} é <b>lista de listas</b>
     * (uma lista de valores por variação); {@code header_text} é lista simples. Só o corpo interessa
     * aqui, e como conferência — a fonte da contagem é o texto.
     */
    @JsonIgnoreProperties(ignoreUnknown = true)
    public record TemplateExample(@JsonProperty("body_text") List<List<String>> bodyText) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record MessageTemplatesResponse(List<MessageTemplate> data, Paging paging) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Paging(Cursors cursors) {}

    @JsonIgnoreProperties(ignoreUnknown = true)
    record Cursors(String before, String after) {}

    // --- Métodos públicos ---

    /**
     * Envia o Flow interativo para o cliente.
     * Chamado quando uma nova mensagem chega e não há sessão ativa.
     *
     * @param phoneNumberId ID do número de WhatsApp da Unit (armazenado em Unit.whatsappPhoneNumberId)
     * @param accessToken   Token de acesso da WABA (armazenado em Tenant.whatsappAccessToken)
     * @param toPhone       Número do destinatário no formato E.164 (ex: +5511999998888)
     * @param flowId        ID do Flow registrado na Meta (armazenado em Tenant.whatsappFlowId)
     * @param flowToken     Token único da sessão — usado para correlacionar a resposta final
     * @param ctaText       Texto do botão de abertura do Flow (máx. 30 caracteres)
     * @param initialData   Dados passados para a primeira tela (pode ser vazio)
     * @return ID da mensagem enviada, ou null em caso de falha não-crítica
     */
    public String sendFlowMessage(String phoneNumberId, String accessToken, String toPhone,
                                  String flowId, String flowToken, String ctaText,
                                  Map<String, Object> initialData) {
        var payload = new SendFlowMessagePayload(
                "whatsapp",
                "individual",
                toPhone,
                "interactive",
                new InteractivePayload(
                        "flow",
                        new BodyPayload("Olá! Clique abaixo para iniciar sua cotação de proteção veicular."),
                        new ActionPayload(
                                "flow",
                                new FlowParameters(
                                        "3",
                                        flowId,
                                        ctaText,
                                        flowToken,
                                        "published",
                                        "navigate",
                                        new FlowActionPayload("TELA_PLACA", initialData.isEmpty() ? null : initialData)
                                )
                        )
                )
        );

        try {
            var response = restClient.post()
                    .uri("/{version}/{phoneNumberId}/messages", apiVersion, phoneNumberId)
                    .header("Authorization", "Bearer " + accessToken)
                    .body(payload)
                    .retrieve()
                    .body(SendMessageResponse.class);

            String messageId = (response != null && response.messages() != null && !response.messages().isEmpty())
                    ? response.messages().getFirst().id()
                    : null;
            log.info("Flow enviado para {} via phoneNumberId={}, messageId={}", toPhone, phoneNumberId, messageId);
            return messageId;
        } catch (Exception e) {
            log.error("Falha ao enviar Flow para {} (phoneNumberId={}): {}", toPhone, phoneNumberId, e.getMessage(), e);
            return null;
        }
    }

    /**
     * Envia mensagem de texto simples.
     * Usado para: lembrete de sessão ativa, fallback de placa não encontrada,
     * confirmação de cotação criada.
     */
    public void sendTextMessage(String phoneNumberId, String accessToken, String toPhone, String text) {
        var payload = new SendTextMessagePayload(
                "whatsapp",
                "individual",
                toPhone,
                "text",
                new TextBody(text)
        );

        try {
            restClient.post()
                    .uri("/{version}/{phoneNumberId}/messages", apiVersion, phoneNumberId)
                    .header("Authorization", "Bearer " + accessToken)
                    .body(payload)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Mensagem de texto enviada para {} via phoneNumberId={}", toPhone, phoneNumberId);
        } catch (Exception e) {
            log.error("Falha ao enviar mensagem de texto para {} (phoneNumberId={}): {}", toPhone, phoneNumberId, e.getMessage(), e);
        }
    }

    /**
     * Envia um <b>template HSM</b> aprovado — o único caminho suportado pela Meta para iniciar
     * conversa fora da janela de 24h desde a última mensagem do destinatário.
     *
     * <p>⚠️ Diferente de {@link #sendTextMessage} e {@link #sendFlowMessage}, este método
     * <b>propaga</b> a exceção em vez de engolir e retornar {@code null}. É deliberado: quem chama é o
     * {@code NotificationDispatcher}, que precisa do erro para classificar a falha entre retentável
     * (5xx, 429, timeout) e permanente (4xx, template reprovado) e registrá-la no histórico. Os dois
     * métodos existentes ficam como estão — têm outros consumidores contando com o comportamento atual.
     *
     * @param toPhone    destinatário em E.164 (ver {@code PhoneNumbers.toE164Br})
     * @param bodyParams valores das variáveis posicionais do corpo do template, na ordem em que foram
     *                   aprovadas na Meta ({@code {{1}}}, {@code {{2}}}, ...)
     * @return o id da mensagem na Meta, para {@code provider_message_id}
     */
    public String sendTemplateMessage(String phoneNumberId, String accessToken, String toPhone,
                                      String templateName, String languageCode, List<String> bodyParams) {
        List<TemplateComponent> components = (bodyParams == null || bodyParams.isEmpty())
                ? null
                : List.of(new TemplateComponent("body",
                        bodyParams.stream().map(p -> new TemplateParameter("text", p)).toList()));

        var payload = new SendTemplateMessagePayload(
                "whatsapp",
                "individual",
                toPhone,
                "template",
                new TemplatePayload(templateName,
                        new TemplateLanguage(languageCode != null ? languageCode : "pt_BR"),
                        components)
        );

        var response = restClient.post()
                .uri("/{version}/{phoneNumberId}/messages", apiVersion, phoneNumberId)
                .header("Authorization", "Bearer " + accessToken)
                .body(payload)
                .retrieve()
                .body(SendMessageResponse.class);

        String messageId = (response != null && response.messages() != null && !response.messages().isEmpty())
                ? response.messages().getFirst().id()
                : null;
        log.info("Template '{}' enviado para {} via phoneNumberId={}, messageId={}",
                templateName, toPhone, phoneNumberId, messageId);
        return messageId;
    }

    /**
     * Registra um novo Flow na WABA do tenant.
     * Chamado durante o onboarding de uma nova operadora.
     * Após a criação, o Flow JSON deve ser publicado via Meta Flow Builder ou via /assets.
     *
     * @param wabaId      ID da WABA do tenant (armazenado em Tenant.whatsappWabaId)
     * @param accessToken Token de acesso da WABA
     * @param flowName    Nome do Flow (visível no Meta Business Manager)
     * @return flow_id gerado pela Meta (deve ser salvo em Tenant.whatsappFlowId)
     */
    public String registerFlow(String wabaId, String accessToken, String flowName) {
        var payload = new CreateFlowRequest(flowName, List.of("OTHER"));

        try {
            var response = restClient.post()
                    .uri("/{version}/{wabaId}/flows", apiVersion, wabaId)
                    .header("Authorization", "Bearer " + accessToken)
                    .body(payload)
                    .retrieve()
                    .body(CreateFlowResponse.class);

            String flowId = response != null ? response.id() : null;
            log.info("Flow '{}' registrado na WABA {}: flowId={}", flowName, wabaId, flowId);
            return flowId;
        } catch (Exception e) {
            log.error("Falha ao registrar Flow na WABA {} (name={}): {}", wabaId, flowName, e.getMessage(), e);
            throw new WhatsAppCloudApiException("Falha ao registrar Flow na WABA: " + e.getMessage(), e);
        }
    }

    /**
     * Faz upload do Flow JSON para um flow já criado na WABA.
     * O flow fica em estado DRAFT após o upload — publique manualmente no Meta Flow Builder
     * ou chame a API de publicação após validar o JSON.
     *
     * @param flowId      ID do flow criado via registerFlow()
     * @param accessToken Token de acesso da WABA
     * @param flowJson    Conteúdo do flow-template.json
     */
    public void uploadFlowJson(String flowId, String accessToken, String flowJson) {
        MultiValueMap<String, Object> body = new LinkedMultiValueMap<>();
        body.add("name", "flow.json");
        body.add("asset_type", "FLOW_JSON");
        body.add("file", new ByteArrayResource(flowJson.getBytes(StandardCharsets.UTF_8)) {
            @Override public String getFilename() { return "flow.json"; }
        });

        try {
            restClient.post()
                    .uri("/{version}/{flowId}/assets", apiVersion, flowId)
                    .header("Authorization", "Bearer " + accessToken)
                    .contentType(MediaType.MULTIPART_FORM_DATA)
                    .body(body)
                    .retrieve()
                    .toBodilessEntity();
            log.info("Flow JSON enviado para flowId={}", flowId);
        } catch (Exception e) {
            log.error("Falha ao fazer upload do Flow JSON para flowId={}: {}", flowId, e.getMessage(), e);
            throw new WhatsAppCloudApiException("Falha ao fazer upload do Flow JSON: " + e.getMessage(), e);
        }
    }

    /**
     * Lista os templates de mensagem da WABA do tenant — <b>todos</b>, não só os aprovados: quem
     * cadastra precisa saber <b>por que</b> um nome não serve ({@code PENDING} é esperar,
     * {@code REJECTED} é refazer), e devolver só os aprovados daria a mesma resposta ("não achei")
     * para os dois casos.
     *
     * <p>Pagina pelo cursor {@code paging.cursors.after}, remontando a própria URI, e <b>não</b> pela
     * URL absoluta de {@code paging.next}: URL absoluta ignora o {@code baseUrl} deste cliente, o que
     * furaria o override {@code app.whatsapp.flows.graph-api-base-url} (usado para apontar para stub) e
     * nos faria requisitar um endereço que veio no corpo da resposta de um terceiro.
     *
     * <p>Lança {@link ExternalApiException} (→ 502), e não a {@link WhatsAppCloudApiException} interna:
     * esta última não está mapeada no {@code GlobalExceptionHandler} e viraria 500 — dizendo ao
     * operador que o erro é nosso quando é da Meta.
     *
     * @param wabaId      {@code Tenant.whatsappWabaId}
     * @param accessToken {@code Tenant.whatsappAccessToken}
     */
    public List<MessageTemplate> listMessageTemplates(String wabaId, String accessToken) {
        List<MessageTemplate> todos = new ArrayList<>();
        String cursor = null;

        for (int pagina = 0; pagina < MAX_PAGINAS_TEMPLATES; pagina++) {
            MessageTemplatesResponse resposta = buscarPagina(wabaId, accessToken, cursor);
            if (resposta == null || resposta.data() == null || resposta.data().isEmpty()) {
                break;
            }
            todos.addAll(resposta.data());

            cursor = resposta.paging() != null && resposta.paging().cursors() != null
                    ? resposta.paging().cursors().after()
                    : null;
            if (cursor == null || cursor.isBlank()) {
                break;
            }
        }

        log.info("WABA {}: {} templates de mensagem lidos da Meta", wabaId, todos.size());
        return todos;
    }

    private MessageTemplatesResponse buscarPagina(String wabaId, String accessToken, String cursor) {
        try {
            return restClient.get()
                    .uri(uriBuilder -> {
                        uriBuilder.path("/{version}/{wabaId}/message_templates")
                                .queryParam("fields", CAMPOS_TEMPLATE)
                                .queryParam("limit", TAMANHO_PAGINA_TEMPLATES);
                        if (cursor != null) {
                            uriBuilder.queryParam("after", cursor);
                        }
                        return uriBuilder.build(apiVersion, wabaId);
                    })
                    // Token no header, nunca na query string: query string vai para log de acesso.
                    .header("Authorization", "Bearer " + accessToken)
                    .retrieve()
                    .body(MessageTemplatesResponse.class);
        } catch (HttpClientErrorException e) {
            // 401/403 é credencial do tenant, não indisponibilidade da Meta — quem chama traduz isso
            // em "arrume a configuração" (400), e mandar 502 apontaria o operador para o lugar errado.
            log.warn("Meta recusou a listagem de templates da WABA {}: {}", wabaId, e.getStatusCode());
            throw e;
        } catch (Exception e) {
            log.error("Falha ao listar templates da WABA {}: {}", wabaId, e.getMessage(), e);
            throw new ExternalApiException(
                    "Falha ao consultar os templates da WABA na Meta: " + e.getMessage(), e);
        }
    }

    public static class WhatsAppCloudApiException extends RuntimeException {
        public WhatsAppCloudApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
