package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;

import javax.crypto.Mac;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.HexFormat;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * validateSignature é FAIL-CLOSED: sem app_secret configurado, rejeita (antes retornava true, deixando
 * o webhook público forjável). Com app_secret, valida o HMAC-SHA256 corretamente.
 */
class WhatsAppWebhookSignatureTest {

    private final WhatsAppWebhookService service = new WhatsAppWebhookService(
            mock(UnitRepository.class),
            mock(WhatsAppFlowSessionService.class),
            mock(WhatsAppFlowCompletionService.class),
            new ObjectMapper());

    private String sign(String body, String secret) throws Exception {
        Mac mac = Mac.getInstance("HmacSHA256");
        mac.init(new SecretKeySpec(secret.getBytes(StandardCharsets.UTF_8), "HmacSHA256"));
        return "sha256=" + HexFormat.of().formatHex(mac.doFinal(body.getBytes(StandardCharsets.UTF_8)));
    }

    @Test
    void noAppSecret_isRejected() {
        assertThat(service.validateSignature("{}", "sha256=abc", null)).isFalse();
        assertThat(service.validateSignature("{}", "sha256=abc", "")).isFalse();
        assertThat(service.validateSignature("{}", "sha256=abc", "   ")).isFalse();
    }

    @Test
    void validSignature_passes() throws Exception {
        String body = "{\"entry\":[]}";
        assertThat(service.validateSignature(body, sign(body, "segredo"), "segredo")).isTrue();
    }

    @Test
    void wrongSignature_isRejected() throws Exception {
        String body = "{\"entry\":[]}";
        assertThat(service.validateSignature(body, sign(body, "outro"), "segredo")).isFalse();
    }
}
