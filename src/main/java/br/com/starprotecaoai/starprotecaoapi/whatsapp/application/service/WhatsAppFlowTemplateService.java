package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.io.ClassPathResource;
import org.springframework.stereotype.Service;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * Gerencia o template do Flow JSON e seu registro na WABA de cada tenant.
 *
 * Fluxo de onboarding de uma nova operadora:
 *   1. Admin configura Tenant.whatsappWabaId e Tenant.whatsappAccessToken no painel
 *   2. Chama registerAndUploadFlow() → cria o Flow + faz upload do JSON
 *   3. Admin revisa o Flow em DRAFT no Meta Flow Builder e publica
 *   4. Salva o flowId retornado em Tenant.whatsappFlowId
 *   5. Admin configura Unit.whatsappPhoneNumberId e habilita Unit.whatsappEnabled = true
 */
@Slf4j
@Service
public class WhatsAppFlowTemplateService {

    private static final String TEMPLATE_PATH = "whatsapp/flow-template.json";

    private final WhatsAppCloudApiClient cloudApiClient;
    private final String flowTemplate;

    public WhatsAppFlowTemplateService(WhatsAppCloudApiClient cloudApiClient) {
        this.cloudApiClient = cloudApiClient;
        this.flowTemplate = loadTemplate();
    }

    /**
     * Registra o Flow na WABA do tenant e faz upload do JSON.
     * O Flow fica em DRAFT — o admin deve revisar e publicar no Meta Flow Builder.
     *
     * @param wabaId       Tenant.whatsappWabaId
     * @param accessToken  Tenant.whatsappAccessToken
     * @param tenantName   Nome da operadora (usado como nome do Flow no Meta)
     * @return flow_id gerado pela Meta — salve em Tenant.whatsappFlowId
     */
    public String registerAndUploadFlow(String wabaId, String accessToken, String tenantName) {
        String flowName = "Cotação — " + tenantName;
        log.info("Registrando Flow '{}' na WABA {}", flowName, wabaId);

        String flowId = cloudApiClient.registerFlow(wabaId, accessToken, flowName);
        cloudApiClient.uploadFlowJson(flowId, accessToken, flowTemplate);

        log.info("Flow registrado e JSON enviado: flowId={}, waba={}", flowId, wabaId);
        return flowId;
    }

    public String getFlowTemplate() {
        return flowTemplate;
    }

    private String loadTemplate() {
        try {
            ClassPathResource resource = new ClassPathResource(TEMPLATE_PATH);
            return new String(resource.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
        } catch (IOException e) {
            log.error("Falha ao carregar flow-template.json do classpath: {}", e.getMessage());
            throw new IllegalStateException("Flow template não encontrado em " + TEMPLATE_PATH, e);
        }
    }
}
