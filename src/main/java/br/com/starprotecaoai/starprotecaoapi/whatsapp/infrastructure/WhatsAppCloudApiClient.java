package br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure;

import com.fasterxml.jackson.annotation.JsonIgnoreProperties;
import com.fasterxml.jackson.annotation.JsonInclude;
import com.fasterxml.jackson.annotation.JsonProperty;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ByteArrayResource;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Component;
import org.springframework.util.LinkedMultiValueMap;
import org.springframework.util.MultiValueMap;
import org.springframework.web.client.RestClient;

import java.nio.charset.StandardCharsets;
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

    public static class WhatsAppCloudApiException extends RuntimeException {
        public WhatsAppCloudApiException(String message, Throwable cause) {
            super(message, cause);
        }
    }
}
