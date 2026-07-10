package br.com.starprotecaoai.starprotecaoapi.config;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

import java.util.List;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    /**
     * Origins permitidas, configuráveis por ambiente via {@code app.cors.allowed-origins} (lista
     * separada por vírgula). Antes era {@code allowedOriginPatterns("*")} combinado com
     * {@code allowCredentials(true)} — refletia qualquer Origin com credenciais liberadas.
     * Aceita padrões (ex.: {@code https://*.starnext.com.br}) para o whitelabel, mantendo credenciais.
     * Em prod, setar a env {@code APP_CORS_ALLOWED_ORIGINS} com os domínios reais.
     */
    @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
    private List<String> allowedOrigins;

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(allowedOrigins.toArray(String[]::new))
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "X-Tenant-ID")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
