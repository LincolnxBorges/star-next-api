package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import com.resend.Resend;
import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.resend")
public class ResendConfig {

    private String apiKey;

    @Bean
    @ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")
    public Resend resend() {
        return new Resend(apiKey);
    }
}
