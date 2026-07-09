package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtAuthenticationFilter;
import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.access.hierarchicalroles.RoleHierarchyImpl;
import org.springframework.security.config.annotation.web.configuration.EnableWebSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.security.web.authentication.UsernamePasswordAuthenticationFilter;

import java.time.OffsetDateTime;
import java.util.Map;

@Configuration
@EnableWebSecurity
@EnableMethodSecurity
@RequiredArgsConstructor
public class SecurityConfig {

    private final JwtAuthenticationFilter jwtAuthenticationFilter;
    private final ObjectMapper objectMapper;

    @Bean
    public SecurityFilterChain securityFilterChain(HttpSecurity http) throws Exception {
        http
            .cors(cors -> {})
            .csrf(csrf -> csrf.disable())
            .sessionManagement(session -> session.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .authorizeHttpRequests(auth -> auth
                .requestMatchers(
                    "/api/v1/auth/login",
                    "/api/v1/auth/refresh",
                    "/api/v1/tenants/slug/**",
                    "/api/v1/tenants/domain/**",
                    "/api/v1/tenants/*/files/*",
                    "/api/v1/public/**",
                    "/swagger-ui/**",
                    "/swagger-ui.html",
                    "/v3/api-docs/**",
                    "/v3/api-docs.yaml",
                    "/actuator/health"
                ).permitAll()
                .anyRequest().authenticated()
            )
            .addFilterBefore(jwtAuthenticationFilter, UsernamePasswordAuthenticationFilter.class)
            .exceptionHandling(ex -> ex
                .authenticationEntryPoint((request, response, authException) -> {
                    response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
                    response.setContentType("application/json");
                    response.getWriter().write(objectMapper.writeValueAsString(Map.of(
                        "status", 401,
                        "error", "Unauthorized",
                        "message", "Authentication required",
                        "timestamp", OffsetDateTime.now().toString()
                    )));
                })
                .accessDeniedHandler((request, response, accessDeniedException) -> {
                    response.setStatus(HttpServletResponse.SC_FORBIDDEN);
                    response.setContentType("application/json");
                    response.getWriter().write(objectMapper.writeValueAsString(Map.of(
                        "status", 403,
                        "error", "Forbidden",
                        "message", "Access denied",
                        "timestamp", OffsetDateTime.now().toString()
                    )));
                })
            );

        return http.build();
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
