package br.com.starprotecaoai.starprotecaoapi.config;

import org.springframework.context.annotation.Configuration;
import org.springframework.web.servlet.config.annotation.CorsRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;

@Configuration
public class CorsConfig implements WebMvcConfigurer {

    @Override
    public void addCorsMappings(CorsRegistry registry) {
        // Public endpoints — any origin
        registry.addMapping("/api/v1/public/**")
                .allowedOrigins("*")
                .allowedMethods("GET", "POST", "OPTIONS")
                .allowedHeaders("Content-Type")
                .maxAge(3600);

        // Authenticated endpoints — restricted origins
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
