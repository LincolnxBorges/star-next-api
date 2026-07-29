package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantCorsOriginRegistry;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;
import org.springframework.web.cors.CorsConfigurationSource;

import java.util.List;

/**
 * Fonte de configuração de CORS que combina as origins da <b>plataforma</b> (estáticas, vindas de
 * {@code app.cors.allowed-origins}) com as origins dos <b>tenants</b> (dinâmicas, derivadas de
 * {@code tenants.custom_domain} pelo {@link TenantCorsOriginRegistry}).
 *
 * <p><b>O invariante que sustenta a segurança disto:</b> padrão vem de configuração, exato vem do
 * banco — nunca o contrário. {@code CorsConfiguration} consulta as duas listas em cascata
 * ({@code allowedOrigins} por igualdade, depois {@code allowedOriginPatterns} por regex), e no regex
 * um {@code *} é traduzido para {@code .*}, que atravessa pontos. Se um valor do banco entrasse em
 * {@code allowedOriginPatterns}, um {@code custom_domain} igual a {@code *} viraria
 * {@code https://app.*} — curinga total, combinado com {@code allowCredentials(true)}. Exatamente o
 * incidente que o javadoc anterior deste pacote registrava
 * ({@code allowedOriginPatterns("*")} + credenciais). Por isso o banco só alimenta
 * {@link CorsConfiguration#setAllowedOrigins}.
 *
 * <p><b>CORS aqui não é isolamento entre tenants.</b> O preflight é avaliado antes do
 * {@code JwtAuthenticationFilter} e encerra a chain, então nunca há tenant no
 * {@code TenantContextHolder} — a allowlist é global e o domínio do tenant A consegue preflight num
 * endpoint do tenant B. Isso não afrouxa nada: CORS é política de navegador, e o isolamento real
 * continua no JWT, no {@code TenantAccessValidator} e no {@code DataScopeSpecs}, nenhum dos quais
 * olha o {@code Origin}. Não tente "escopar CORS por tenant" achando que ganha isolamento.
 */
public class TenantAwareCorsConfigurationSource implements CorsConfigurationSource {

    private static final String API_PREFIX = "/api/";

    private final List<String> staticOriginPatterns;
    private final TenantCorsOriginRegistry tenantOrigins;

    public TenantAwareCorsConfigurationSource(List<String> staticOriginPatterns,
                                              TenantCorsOriginRegistry tenantOrigins) {
        this.staticOriginPatterns = List.copyOf(staticOriginPatterns);
        this.tenantOrigins = tenantOrigins;
    }

    @Override
    public CorsConfiguration getCorsConfiguration(HttpServletRequest request) {
        if (!isApiRequest(request)) {
            // Reproduz o escopo do antigo addMapping("/api/**"): Swagger e /actuator/health nunca
            // tiveram CORS. Devolver null não é rejeição — o processor apenas segue a chain sem header.
            return null;
        }

        CorsConfiguration config = new CorsConfiguration();
        // INVARIANTE: só configuração aqui. Aceita curinga (ex.: https://*.starnext.com.br).
        config.setAllowedOriginPatterns(staticOriginPatterns);

        // INVARIANTE: só banco aqui, e a comparação é exata. Origin desconhecida NÃO entra —
        // e não devolvemos null nesse caso: devolver a config faz o checkOrigin reprovar,
        // resultando em 403 sem nenhum header, que é a resposta correta ao preflight hostil.
        String origin = request.getHeader("Origin");
        if (tenantOrigins.isAllowed(origin)) {
            config.setAllowedOrigins(List.of(origin));
        }

        config.setAllowedMethods(List.of("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization", "Content-Type", "X-Tenant-ID"));
        config.setAllowCredentials(true);
        config.setMaxAge(3600L);
        return config;
    }

    /**
     * Usa a URI crua ({@code getRequestURI}), não decodificada, de propósito: uma tentativa de
     * escapar o prefixo com {@code /%61pi/...} falha o {@code startsWith} e cai em {@code null} —
     * falha fechado. Comparar contra o caminho decodificado abriria divergência entre o que o filtro
     * vê e o que o {@code DispatcherServlet} roteia.
     */
    private static boolean isApiRequest(HttpServletRequest request) {
        String uri = request.getRequestURI();
        if (uri == null) return false;
        String context = request.getContextPath();
        String path = (context != null && !context.isEmpty() && uri.startsWith(context))
                ? uri.substring(context.length())
                : uri;
        return path.startsWith(API_PREFIX);
    }
}
