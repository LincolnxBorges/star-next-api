package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.resend")
public class ResendConfig {

    private String apiKey;

    /**
     * Base da API da Resend. O SDK tinha a URL cravada numa constante; deixá-la configurável é o que
     * permite apontar uma instância de teste para um endpoint que não responde e verificar que o
     * timeout de fato existe — sem recompilar.
     */
    private String baseUrl = "https://api.resend.com";

    /**
     * Sem chave, o bean não existe e o {@code EmailService} some junto (mesma condição), fazendo o
     * dispatcher registrar a linha como falha permanente com motivo explícito. É o comportamento de
     * sempre; só o tipo do bean mudou (ver {@link ResendEmailClient} para o porquê de sair do SDK).
     */
    @Bean
    @ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")
    public ResendEmailClient resendEmailClient(RestClient.Builder restClientBuilder) {
        return new ResendEmailClient(restClientBuilder, baseUrl, apiKey);
    }
}
