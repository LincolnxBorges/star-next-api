package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.whatsapp")
public class WhatsAppConfig {
    private String apiUrl;
    private String apiToken;
}
