package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantCorsOriginRegistry;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.options;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova o <b>wiring</b> do CORS dinâmico, que nenhum teste unitário cobre: que o {@code .cors(...)} do
 * {@code SecurityConfig} pegou o nosso bean, que o {@code CorsFilter} roda antes do
 * {@code JwtAuthenticationFilter} (preflight não carrega {@code Authorization}) e que os headers
 * realmente saem na resposta.
 *
 * <p>É o teste que pega a falha mais cara possível desta mudança: se o bean não for encontrado, o
 * Spring Security cai no fallback do MVC — que ficou vazio quando o {@code CorsConfig} deixou de ser
 * um {@code WebMvcConfigurer} —, e o CORS some em produção <em>sem</em> quebrar o contexto nem o
 * health check. O bluegreen promoveria a máquina normalmente.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class DynamicCorsIntegrationTest {

    private static final String API_PATH = "/api/v1/auth/login";
    private static final String CUSTOM_DOMAIN = "cliente-e2e.com.br";
    private static final String TENANT_ORIGIN = "https://app." + CUSTOM_DOMAIN;

    /** Usuário do seed (V7): {@code tenants.owner_id} tem FK para {@code users}. */
    private static final UUID SEEDED_OWNER_ID = UUID.fromString("a0000000-0000-0000-0000-000000000001");

    @Autowired MockMvc mockMvc;
    @Autowired TenantRepository tenantRepository;
    @Autowired TenantCorsOriginRegistry registry;

    private Tenant tenant;

    @BeforeEach
    void seedTenantWithCustomDomain() {
        tenantRepository.findByCustomDomain(CUSTOM_DOMAIN).ifPresent(tenantRepository::delete);

        tenant = tenantRepository.save(Tenant.builder()
                .slug("cliente-e2e-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Cliente E2E")
                .customDomain(CUSTOM_DOMAIN)
                .ownerId(SEEDED_OWNER_ID)
                .active(true)
                .build());

        registry.refresh();
    }

    @Test
    void preflightDeDominioCustomizadoRecebeOsHeaders() throws Exception {
        mockMvc.perform(options(API_PATH)
                        .header("Origin", TENANT_ORIGIN)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", TENANT_ORIGIN))
                .andExpect(header().string("Access-Control-Allow-Credentials", "true"));
    }

    @Test
    void originEstaticaDaPlataformaContinuaFuncionando() throws Exception {
        mockMvc.perform(options(API_PATH)
                        .header("Origin", "https://admin.starnext.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://admin.starnext.example"));
    }

    @Test
    void curingaDaPlataformaContinuaFuncionando() throws Exception {
        mockMvc.perform(options(API_PATH)
                        .header("Origin", "https://acme.app.starnext.example")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", "https://acme.app.starnext.example"));
    }

    @Test
    void originDesconhecidaEhRejeitadaSemHeader() throws Exception {
        // As duas asserções juntas de propósito: o 403 sozinho poderia vir de outra coisa da chain.
        mockMvc.perform(options(API_PATH)
                        .header("Origin", "https://evil.com")
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void tenantDesativadoPerdeOCors() throws Exception {
        tenant.setActive(false);
        tenantRepository.save(tenant);
        registry.refresh();

        mockMvc.perform(options(API_PATH)
                        .header("Origin", TENANT_ORIGIN)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void foraDeApiNaoEhRejeitadoNemGanhaHeader() throws Exception {
        // /actuator/health nunca teve CORS. Devolver null não rejeita: o processor segue a chain.
        // Se este teste passar a dar 403, é sinal de que o comportamento do DefaultCorsProcessor mudou.
        mockMvc.perform(options("/actuator/health")
                        .header("Origin", "https://evil.com")
                        .header("Access-Control-Request-Method", "GET"))
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }
}
