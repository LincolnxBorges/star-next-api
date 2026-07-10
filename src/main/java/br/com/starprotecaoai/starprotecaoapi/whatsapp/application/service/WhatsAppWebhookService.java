package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.WhatsAppWebhookPayload;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.security.InvalidKeyException;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;

@Slf4j
@Service
@RequiredArgsConstructor
public class WhatsAppWebhookService {

    private final UnitRepository unitRepository;
    private final WhatsAppFlowSessionService flowSessionService;
    private final WhatsAppFlowCompletionService flowCompletionService;
    private final ObjectMapper objectMapper;

    /**
     * Ponto de entrada principal: valida assinatura e roteia os eventos.
     *
     * A validação da assinatura HMAC requer o app_secret do tenant, então o fluxo é:
     * 1. Deserializa o body para extrair phone_number_id
     * 2. Busca a Unit → Tenant pelo phone_number_id
     * 3. Valida HMAC com o app_secret do Tenant
     * 4. Processa as mensagens
     */
    public void processRawEvent(String rawBody, String signatureHeader) {
        WhatsAppWebhookPayload payload = deserialize(rawBody);
        if (payload == null || payload.entry() == null || payload.entry().isEmpty()) {
            log.warn("Webhook recebido com payload vazio ou inválido");
            return;
        }

        payload.entry().forEach(entry -> {
                if (entry.changes() == null) return; // payload malformado (endpoint público) não pode dar NPE/500
                entry.changes().forEach(change -> {
                    if (!"messages".equals(change.field())) return;

                    var value = change.value();
                    if (value == null || value.metadata() == null) return;

                    String phoneNumberId = value.metadata().phoneNumberId();
                    Unit unit = findUnit(phoneNumberId);
                    if (unit == null) return;

                    Tenant tenant = unit.getTenant();
                    if (!validateSignature(rawBody, signatureHeader, tenant.getWhatsappAppSecret())) {
                        log.warn("Assinatura HMAC inválida para phoneNumberId={}", phoneNumberId);
                        return;
                    }

                    List<WhatsAppWebhookPayload.Message> messages = value.messages();
                    if (messages == null || messages.isEmpty()) return;

                    messages.forEach(msg -> routeMessage(unit, tenant, msg));
                });
        });
    }

    // --- roteamento de mensagens ---

    private void routeMessage(Unit unit, Tenant tenant, WhatsAppWebhookPayload.Message message) {
        String fromPhone = message.from();

        if ("interactive".equals(message.type())
                && message.interactive() != null
                && "nfm_reply".equals(message.interactive().type())) {
            handleFlowCompletion(unit, tenant, fromPhone, message.interactive().nfmReply());
            return;
        }

        // Qualquer outra mensagem (texto, áudio, imagem...) dispara o fluxo de cotação
        handleIncomingMessage(unit, tenant, fromPhone);
    }

    private void handleIncomingMessage(Unit unit, Tenant tenant, String fromPhone) {
        if (!unit.isWhatsappEnabled()) {
            log.debug("WhatsApp não habilitado para unit={}", unit.getId());
            return;
        }
        if (tenant.getWhatsappFlowId() == null || tenant.getWhatsappFlowId().isBlank()) {
            log.warn("whatsapp_flow_id não configurado para tenant={} — ignorando mensagem de {}",
                    tenant.getId(), fromPhone);
            return;
        }
        flowSessionService.handleIncomingMessage(unit, tenant, fromPhone);
    }

    /**
     * Processa a conclusão de um Flow (nfm_reply).
     * Delega para WhatsAppFlowCompletionService que cria a Quotation e envia confirmação.
     */
    private void handleFlowCompletion(Unit unit, Tenant tenant,
                                      String fromPhone, WhatsAppWebhookPayload.NfmReply nfmReply) {
        if (nfmReply == null || nfmReply.responseJson() == null) {
            log.warn("nfm_reply sem response_json de {}", fromPhone);
            return;
        }
        log.info("Flow concluído por {} na unit={} — criando cotação", fromPhone, unit.getId());
        flowCompletionService.process(unit, tenant, fromPhone, nfmReply.responseJson());
    }

    // --- validação de assinatura ---

    /**
     * Valida o header X-Hub-Signature-256 usando HMAC-SHA256 com o app_secret do tenant.
     * Retorna false (sem lançar exceção) para não expor detalhes ao atacante.
     */
    public boolean validateSignature(String rawBody, String signatureHeader, String appSecret) {
        if (appSecret == null || appSecret.isBlank()) {
            // Fail-closed: sem app_secret não há como validar o HMAC. Aceitar seria deixar o webhook
            // público forjável (criar cotações falsas / disparar Flows pela conta Meta do tenant). A
            // ativação do WhatsApp de uma unit deve exigir o app_secret configurado no tenant.
            log.warn("app_secret não configurado para o tenant — rejeitando webhook (fail-closed)");
            return false;
        }
        if (signatureHeader == null || !signatureHeader.startsWith("sha256=")) {
            log.warn("Header X-Hub-Signature-256 ausente ou formato inválido");
            return false;
        }

        try {
            String expected = signatureHeader.substring("sha256=".length());
            Mac mac = Mac.getInstance("HmacSHA256");
            mac.init(new SecretKeySpec(appSecret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
            byte[] hmac = mac.doFinal(rawBody.getBytes(StandardCharsets.UTF_8));
            String actual = HexFormat.of().formatHex(hmac);

            // MessageDigest.isEqual usa comparação em tempo constante — previne timing attacks
            return MessageDigest.isEqual(actual.getBytes(StandardCharsets.UTF_8),
                    expected.getBytes(StandardCharsets.UTF_8));
        } catch (NoSuchAlgorithmException | InvalidKeyException e) {
            log.error("Falha no cálculo HMAC da assinatura do webhook: {}", e.getMessage());
            return false;
        }
    }

    // --- helpers ---

    private Unit findUnit(String phoneNumberId) {
        if (phoneNumberId == null || phoneNumberId.isBlank()) return null;
        return unitRepository.findByWhatsappPhoneNumberIdWithTenant(phoneNumberId)
                .orElseGet(() -> {
                    log.warn("Nenhuma unit ativa encontrada para phoneNumberId={}", phoneNumberId);
                    return null;
                });
    }

    private WhatsAppWebhookPayload deserialize(String rawBody) {
        try {
            return objectMapper.readValue(rawBody, WhatsAppWebhookPayload.class);
        } catch (Exception e) {
            log.error("Falha ao deserializar payload do webhook: {}", e.getMessage());
            return null;
        }
    }
}
