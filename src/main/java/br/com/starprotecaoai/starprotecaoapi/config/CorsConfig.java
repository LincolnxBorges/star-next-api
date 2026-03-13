package br.com.starprotecaoai.starprotecaoapi.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        registry.addMapping("/api/**")
                .allowedOriginPatterns(
                    "http://localhost:3000",
                    "http://localhost:5173",
                    "http://*.localhost:3000",
                    "http://*.localhost:5173",
                    "https://starprotecaoai.com.br",
                    "https://*.starprotecaoai.com.br"
                )
                .allowedMethods("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS")
                .allowedHeaders("Authorization", "Content-Type", "X-Tenant-ID")
                .allowCredentials(true)
                .maxAge(3600);
    }
}
