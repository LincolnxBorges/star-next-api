package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Slf4j
@Component
public class WhatsAppClient {

    private final WhatsAppConfig config;
    private final RestClient restClient;

    public WhatsAppClient(WhatsAppConfig config) {
        this.config = config;
        this.restClient = RestClient.builder()
                .baseUrl(config.getApiUrl() != null && !config.getApiUrl().isBlank() ? config.getApiUrl() : "http://localhost")
                .build();
    }

    public void sendMessage(String phone, String message) {
        if (config.getApiUrl() == null || config.getApiUrl().isBlank()) {
            log.warn("WhatsApp API URL not configured. Skipping message to {}", phone);
            return;
        }

        try {
            restClient.post()
                    .uri("/message/sendText")
                    .header("apikey", config.getApiToken())
                    .body(Map.of(
                            "number", phone,
                            "text", message
                    ))
                    .retrieve()
                    .toBodilessEntity();
            log.info("WhatsApp message sent to {}", phone);
        } catch (Exception e) {
            log.error("Failed to send WhatsApp message to {}: {}", phone, e.getMessage(), e);
        }
    }
}
