package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantCorsOriginRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

@Configuration
public class CorsConfig {

    /**
     * Origins da <b>plataforma</b>, configuráveis por ambiente via {@code app.cors.allowed-origins}
     * (lista separada por vírgula). Aceita padrões (ex.: {@code https://*.starnext.com.br}) para o
     * whitelabel de subdomínio, mantendo credenciais.
     *
     * <p>Antes era {@code allowedOriginPatterns("*")} combinado com {@code allowCredentials(true)} —
     * refletia qualquer Origin com credenciais liberadas.
     *
     * <p>Esta lista deixou de ser o cadastro de clientes: os domínios customizados dos tenants são
     * resolvidos do banco pelo {@link TenantCorsOriginRegistry}. Aqui ficam só as origins da própria
     * Star Next (localhost em dev, {@code admin.} e {@code *.app.} em prod) — <b>não</b> acrescente
     * domínio de cliente aqui, senão volta o acoplamento com deploy que a mudança removeu.
     */
    @Value("${app.cors.allowed-origins:http://localhost:5173,http://localhost:3000}")
    private List<String> allowedOrigins;

    /**
     * Esta classe já foi um {@code WebMvcConfigurer} com {@code addCorsMappings}. Virou um bean
     * {@link CorsConfigurationSource} porque a allowlist passou a ter uma parte dinâmica, e manter as
     * duas fontes seria pior que qualquer uma isolada: o {@code CorsFilter} do Spring Security (que
     * responde o preflight) leria este bean, enquanto o {@code HandlerMapping} do MVC continuaria
     * lendo a {@code CorsRegistry} — que só conhece as origins estáticas. Preflight e requisição real
     * passariam a discordar, que é a classe de bug mais cara de diagnosticar em CORS, porque o
     * DevTools mostra o preflight verde.
     *
     * <p>O nome do método importa: {@code .cors()} do Spring Security procura, na ordem, um bean
     * chamado {@code corsFilter} e depois {@code corsConfigurationSource}. Mesmo assim o
     * {@code SecurityConfig} injeta este bean explicitamente — um rename inocente aqui faria o
     * Security cair no fallback do MVC, que agora está vazio, desligando o CORS em produção sem
     * quebrar o contexto nem o health check.
     */
    @Bean
    public CorsConfigurationSource corsConfigurationSource(TenantCorsOriginRegistry tenantCorsOriginRegistry) {
        return new TenantAwareCorsConfigurationSource(allowedOrigins, tenantCorsOriginRegistry);
    }
}
