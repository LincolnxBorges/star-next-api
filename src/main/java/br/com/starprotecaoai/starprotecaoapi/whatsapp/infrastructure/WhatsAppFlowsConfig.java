package br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.whatsapp.flows")
public class WhatsAppFlowsConfig {

    /** Chave privada RSA em base64 (sem headers PEM) — registrada uma vez por instância do servidor. */
    private String privateKey;

    /** Token de verificação do webhook (você define, configurado no Meta Developer Console). */
    private String webhookVerifyToken;

    private String graphApiBaseUrl;
    private String graphApiVersion;
}
