package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtAuthenticationFilter;
import br.com.starprotecaoai.starprotecaoapi.shared.dto.ErrorResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.PublicRateLimitFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;
import org.springframework.security.web.context.SecurityContextRepository;
import org.springframework.web.cors.CorsConfigurationSource;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final PublicRateLimitFilter publicRateLimitFilter;
    private final ObjectMapper objectMapper;

    /**
     * O {@code CorsConfigurationSource} é injetado explicitamente, e não deixado para a resolução
     * implícita de {@code .cors(cors -> {})}. Aquela forma depende de o bean se chamar literalmente
     * {@code corsConfigurationSource}; se não achar, o Spring Security cai no fallback do MVC, que
     * desde a migração do {@code CorsConfig} não tem mais nenhum mapping. O resultado seria CORS
     * desligado em produção com o contexto subindo normalmente e o health check passando — falha
     * silenciosa que o bluegreen promoveria. Injetar transforma isso em erro de compilação.
     */
    @Bean
    public SecurityFilterChain securityFilterChain(
            HttpSecurity http,
            CorsConfigurationSource corsConfigurationSource,
            SecurityContextRepository securityContextRepository) throws Exception {
        http
            .cors(cors -> cors.configurationSource(corsConfigurationSource))
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .securityContext(context -> context.securityContextRepository(securityContextRepository))
            .authorizeHttpRequests(auth -> auth
                // Streaming (SSE do assistente de IA) faz o container RE-DESPACHAR a mesma requisição com
                // DispatcherType.ASYNC ao final. O JwtAuthenticationFilter (OncePerRequestFilter) não roda nesse
                // re-despacho, mas o SecurityContextHolderFilter roda e recarrega o contexto do
                // securityContextRepository — onde o filtro JWT o salvou no dispatch REQUEST. Assim o ASYNC é
                // reautorizado com o principal real pelas regras abaixo, sem exceção por dispatch type.
                // O ERROR continua liberado: erro em endpoint público (/public/**) é despachado sem contexto
                // nenhum e precisa chegar ao BasicErrorController. Nenhum cliente emite um dispatch ERROR —
                // GET /error direto chega como REQUEST e cai no anyRequest().authenticated().
                .dispatcherTypeMatchers(DispatcherType.ERROR).permitAll()
                // Só o GET de download de arquivo é público — restringir por método evita que um
                // DELETE /files/{id} anônimo passe pela filter chain (hoje só barrado pelo @PreAuthorize).
                .requestMatchers(HttpMethod.GET, "/api/v1/tenants/*/files/*").permitAll()
                .requestMatchers(
                    "/api/v1/auth/login",
                    "/api/v1/auth/refresh",
                    "/api/v1/tenants/slug/**",
                    "/api/v1/tenants/domain/**",
                    "/api/v1/public/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/v3/api-docs/**",
                    "/v3/api-docs.yaml",
                    "/actuator/health"
                ).permitAll()
                .anyRequest().authenticated()
            )
            // O rate limit do funil público entra ANTES da autenticação: ele protege endpoints
            // anônimos e não depende de SecurityContext. Registrar aqui (e não só deixar o Boot
            // auto-registrar o @Component) garante que ele rode dentro desta chain, antes do handler.
            // Ambas as registrações apontam para o mesmo bean e ele estende OncePerRequestFilter, então
            // o balde é consumido uma vez por requisição, não duas.
            .addFilterBefore(publicRateLimitFilter, UsernamePasswordAuthenticationFilter.class)
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write(objectMapper.writeValueAsString(
                        ErrorResponse.of(401, "Unauthorized", "Authentication required")));
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write(objectMapper.writeValueAsString(
                        ErrorResponse.of(403, "Forbidden", "Access denied")));
                })
            );

        return http.build();
    }

    /**
     * Repositório onde o {@link JwtAuthenticationFilter} salva o contexto autenticado e de onde o
     * {@code SecurityContextHolderFilter} o recarrega no re-despacho ASYNC do streaming. Bean único e
     * registrado explicitamente na chain para que os dois usem a mesma instância — sem depender do default
     * que o {@code SessionManagementConfigurer} escolhe para {@code STATELESS}. Guarda o contexto num
     * atributo da requisição: nada de sessão, nada sobrevive à requisição. {@code static} porque o
     * próprio {@code SecurityConfig} recebe o filtro JWT no construtor — método de instância seria ciclo.
     */
    @Bean
    static SecurityContextRepository securityContextRepository() {
        return new RequestAttributeSecurityContextRepository();
    }

    /**
     * Hierarquia de papéis: {@code PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER}.
     *
     * <p>{@code CustomUserDetails} concede a um platform admin apenas a authority
     * {@code ROLE_PLATFORM_ADMIN}, então sem hierarquia todo {@code @PreAuthorize("hasAnyRole('OWNER',...)")}
     * respondia 403 <em>antes</em> de o handler executar — tornando inalcançável o bypass cross-tenant já
     * existente no {@code TenantAccessValidator}. Com a hierarquia, {@code ROLE_PLATFORM_ADMIN} implica todos
     * os papéis de tenant, e o invariante "PLATFORM_ADMIN cruza tenants" passa a valer em todo endpoint anotado.
     *
     * <p>Publicar o bean {@link RoleHierarchy} é suficiente: a partir do Spring Security 6.3 o method
     * security ({@code @PreAuthorize}) e a autorização a nível de request detectam este bean automaticamente.
     */
    @Bean
    static RoleHierarchy roleHierarchy() {
        return RoleHierarchyImpl.withDefaultRolePrefix()
                .role("PLATFORM_ADMIN").implies("OWNER")
                .role("OWNER").implies("ADMIN")
                .role("ADMIN").implies("MANAGER")
                .role("MANAGER").implies("SELLER")
                .build();
    }
}
