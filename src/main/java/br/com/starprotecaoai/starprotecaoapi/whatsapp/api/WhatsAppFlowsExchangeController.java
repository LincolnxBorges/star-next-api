package br.com.starprotecaoai.starprotecaoapi.whatsapp.api;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.FlowExchangeRequest;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.dto.FlowExchangeResponse;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowsExchangeService;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppFlowsCryptoService;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.Map;

/**
 * Endpoint de data exchange do WhatsApp Flows.
 *
 * A Meta chama este endpoint a cada submissão de tela pelo usuário durante o Flow.
 * O body é sempre criptografado (RSA + AES-GCM) — a chave privada RSA garante
 * que somente este servidor pode decifrar os dados, tornando o HMAC opcional aqui.
 */
@Slf4j
@RestController
@RequestMapping("/api/v1/public/whatsapp")
@RequiredArgsConstructor
@Tag(name = "WhatsApp", description = "Webhooks e Data Exchange do WhatsApp Business Platform")
public class WhatsAppFlowsExchangeController {

    private final WhatsAppFlowsCryptoService cryptoService;
    private final WhatsAppFlowsExchangeService exchangeService;
    private final ObjectMapper objectMapper;

    /**
     * Recebe o payload criptografado da Meta, processa a tela atual do Flow
     * e retorna a resposta cifrada com a próxima tela.
     *
     * Campos esperados no body:
     *   - encrypted_aes_key   (base64)
     *   - encrypted_flow_data (base64)
     *   - initial_vector      (base64)
     */
    @Operation(summary = "Data exchange endpoint do WhatsApp Flows (criptografado)")
    @PostMapping(value = "/flows/exchange", produces = MediaType.TEXT_PLAIN_VALUE)
    public ResponseEntity<String> exchange(
            @RequestBody Map<String, String> encryptedBody) {

        String encryptedAesKey  = encryptedBody.get("encrypted_aes_key");
        String encryptedFlowData = encryptedBody.get("encrypted_flow_data");
        String initialVector    = encryptedBody.get("initial_vector");

        if (encryptedAesKey == null || encryptedFlowData == null || initialVector == null) {
            log.warn("Exchange endpoint: campos de criptografia ausentes no body");
            return ResponseEntity.badRequest().build();
        }

        // 1. Decifrar payload (RSA-OAEP + AES-GCM)
        WhatsAppFlowsCryptoService.DecryptionResult decrypted;
        try {
            decrypted = cryptoService.decrypt(encryptedAesKey, encryptedFlowData, initialVector);
        } catch (WhatsAppFlowsCryptoService.WhatsAppFlowsCryptoException e) {
            log.error("Falha ao decifrar payload do exchange: {}", e.getMessage());
            return ResponseEntity.status(421).build();
        }

        // 2. Deserializar request
        FlowExchangeRequest request;
        try {
            request = objectMapper.readValue(decrypted.json(), FlowExchangeRequest.class);
        } catch (Exception e) {
            log.error("Falha ao deserializar FlowExchangeRequest: {}", e.getMessage());
            return ResponseEntity.badRequest().build();
        }

        log.debug("Exchange: action={}, screen={}, flowToken={}",
                request.action(), request.screen(), request.flowToken());

        // 3. Processar lógica de negócio
        FlowExchangeResponse response = exchangeService.process(request);

        // 4. Serializar e cifrar resposta
        String encryptedResponse;
        try {
            String responseJson = objectMapper.writeValueAsString(response);
            encryptedResponse = cryptoService.encrypt(responseJson, decrypted.aesKey(), decrypted.initialVector());
        } catch (Exception e) {
            log.error("Falha ao cifrar resposta do exchange: {}", e.getMessage());
            return ResponseEntity.internalServerError().build();
        }

        return ResponseEntity.ok(encryptedResponse);
    }
}
