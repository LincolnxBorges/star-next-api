package br.com.starprotecaoai.starprotecaoapi.whatsapp.api;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppWebhookService;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppFlowsConfig;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

@Slf4j
@RestController
@RequestMapping("/api/v1/public/whatsapp")
@RequiredArgsConstructor
@Tag(name = "WhatsApp", description = "Webhooks do WhatsApp Business Platform")
public class WhatsAppWebhookController {

    private final WhatsAppWebhookService webhookService;
    private final WhatsAppFlowsConfig flowsConfig;

    /**
     * Verificação do webhook pela Meta (GET challenge).
     * A Meta chama este endpoint ao configurar o webhook no Developer Console.
     */
    @Operation(summary = "Verificação do webhook Meta (GET challenge)")
    @GetMapping("/webhook")
    public ResponseEntity<String> verify(
            @RequestParam("hub.mode") String mode,
            @RequestParam("hub.challenge") String challenge,
            @RequestParam("hub.verify_token") String verifyToken) {

        if (!"subscribe".equals(mode)) {
            log.warn("Webhook verify: hub.mode inesperado '{}'", mode);
            return ResponseEntity.status(403).build();
        }

        String configuredToken = flowsConfig.getWebhookVerifyToken();
        if (configuredToken == null || !configuredToken.equals(verifyToken)) {
            log.warn("Webhook verify: token inválido recebido");
            return ResponseEntity.status(403).build();
        }

        log.info("Webhook Meta verificado com sucesso");
        return ResponseEntity.ok(challenge);
    }

    /**
     * Recebe todos os eventos do WhatsApp: mensagens recebidas, status de entrega
     * e conclusão de Flows (nfm_reply).
     *
     * O body é recebido como String para permitir a validação HMAC-SHA256
     * antes de qualquer deserialização.
     */
    @Operation(summary = "Recebe eventos do WhatsApp (mensagens e conclusão de Flows)")
    @PostMapping("/webhook")
    public ResponseEntity<Void> receive(
            @RequestHeader(value = "X-Hub-Signature-256", required = false) String signature,
            @RequestBody String rawBody) {

        log.debug("Webhook recebido — tamanho do body: {} bytes", rawBody.length());
        // Meta exige 200 OK imediato — qualquer coisa diferente causa reenvio e pode desabilitar o webhook.
        // O processamento é best-effort: falhas são logadas, nunca propagadas como não-200.
        try {
            webhookService.processRawEvent(rawBody, signature);
        } catch (Exception e) {
            log.error("Falha ao processar webhook do WhatsApp: {}", e.getMessage(), e);
        }

        return ResponseEntity.ok().build();
    }
}
