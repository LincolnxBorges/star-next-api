package br.com.starprotecaoai.starprotecaoapi.config;

import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantCorsOriginRegistry;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.cors.CorsConfiguration;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Cobre o invariante central do CORS dinâmico: <b>padrão vem de configuração, exato vem do banco</b>.
 * O caso que mais importa aqui é o negativo — origin desconhecida não pode receber
 * {@code Access-Control-Allow-Origin} —, porque é ele que prova que derivar a allowlist do banco
 * não afrouxou a política.
 */
@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class TenantAwareCorsConfigurationSourceTest {

    private static final List<String> STATIC_ORIGINS =
            List.of("https://admin.starnext.com.br", "https://*.starnext.com.br");

    @Mock TenantCorsOriginRegistry registry;

    private TenantAwareCorsConfigurationSource source() {
        return new TenantAwareCorsConfigurationSource(STATIC_ORIGINS, registry);
    }

    private static MockHttpServletRequest apiRequest(String origin) {
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/api/v1/auth/login");
        if (origin != null) request.addHeader("Origin", origin);
        return request;
    }

    /** Reproduz a decisão real do Spring: allowedOrigins (exato) e depois allowedOriginPatterns (regex). */
    private String check(String origin) {
        CorsConfiguration config = source().getCorsConfiguration(apiRequest(origin));
        return config == null ? null : config.checkOrigin(origin);
    }

    @Test
    void originEstaticaExataDaPlataformaEhPermitida() {
        assertThat(check("https://admin.starnext.com.br")).isEqualTo("https://admin.starnext.com.br");
    }

    @Test
    void curingaDaPlataformaAtravessaPontos() {
        // O `*` do Spring vira `.*` no regex, então casa subdomínio de dois níveis. É o que sustenta
        // o whitelabel em {slug}.app.starnext.com.br sem cadastrar cada slug.
        assertThat(check("https://acme.app.starnext.com.br")).isEqualTo("https://acme.app.starnext.com.br");
    }

    @Test
    void originDeTenantVindaDoBancoEhPermitida() {
        when(registry.isAllowed("https://app.cliente.com.br")).thenReturn(true);
        assertThat(check("https://app.cliente.com.br")).isEqualTo("https://app.cliente.com.br");
    }

    @Test
    void originDesconhecidaNaoRecebeHeader() {
        when(registry.isAllowed(anyString())).thenReturn(false);

        CorsConfiguration config = source().getCorsConfiguration(apiRequest("https://evil.com"));

        // Devolve config (não null) de propósito: é isso que faz o processor reprovar com 403 sem
        // header, em vez de simplesmente seguir a chain.
        assertThat(config).isNotNull();
        assertThat(config.checkOrigin("https://evil.com")).isNull();
    }

    @Test
    void dominioNuDoClienteNaoEhPermitido() {
        // Só `app.{dominio}` entra na allowlist — o site institucional do cliente fica de fora.
        when(registry.isAllowed(anyString())).thenReturn(false);
        assertThat(check("https://cliente.com.br")).isNull();
        assertThat(check("https://appcliente.com.br")).isNull();
    }

    @Test
    void valorSujoDoBancoNuncaViraCuringa() {
        // Simula um valor que escapou de todas as validações e chegou aqui contendo `*`.
        // Ele só pode aterrissar em allowedOrigins (match exato); cair em allowedOriginPatterns
        // seria curinga de verdade, porque lá o `*` vira `.*` e atravessa pontos.
        String sujo = "https://app.*.evil.com";
        when(registry.isAllowed(sujo)).thenReturn(true);

        CorsConfiguration config = source().getCorsConfiguration(apiRequest(sujo));

        assertThat(config.getAllowedOriginPatterns()).containsExactlyElementsOf(STATIC_ORIGINS);
        assertThat(config.getAllowedOrigins()).containsExactly(sujo);
        // O `*` não expandiu: nenhum subdomínio de evil.com passa.
        assertThat(config.checkOrigin("https://app.qualquer.evil.com")).isNull();
        assertThat(config.checkOrigin("https://evil.com")).isNull();
    }

    @Test
    void springRecusaCuringaLiteralComCredenciais() {
        // Segunda barreira, independente da nossa validação: se o valor fosse literalmente "*",
        // o próprio CorsConfiguration se recusa a servir, porque "*" é incompatível com
        // allowCredentials(true). Vira erro em runtime — nunca um Access-Control-Allow-Origin
        // universal. Documentado como teste para que ninguém "conserte" isso removendo o guard.
        when(registry.isAllowed("*")).thenReturn(true);
        CorsConfiguration config = source().getCorsConfiguration(apiRequest("*"));

        assertThat(config.getAllowedOriginPatterns()).containsExactlyElementsOf(STATIC_ORIGINS);
        assertThatThrownBy(() -> config.checkOrigin("https://qualquer.coisa.com"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("allowCredentials");
    }

    @Test
    void foraDeApiNaoTemCors() {
        // Reproduz o escopo do antigo addMapping("/api/**"): Swagger e actuator nunca tiveram CORS.
        for (String path : List.of("/actuator/health", "/swagger-ui/index.html", "/v3/api-docs")) {
            MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", path);
            request.addHeader("Origin", "https://evil.com");
            assertThat(source().getCorsConfiguration(request)).as(path).isNull();
        }
    }

    @Test
    void prefixoCodificadoNaoEscapaDoEscopo() {
        // /%61pi/ decodifica para /api/. Comparar contra a URI crua faz falhar fechado.
        MockHttpServletRequest request = new MockHttpServletRequest("OPTIONS", "/%61pi/v1/auth/login");
        request.addHeader("Origin", "https://evil.com");
        assertThat(source().getCorsConfiguration(request)).isNull();
    }

    @Test
    void configPreservaMetodosHeadersECredenciais() {
        CorsConfiguration config = source().getCorsConfiguration(apiRequest("https://admin.starnext.com.br"));

        assertThat(config.getAllowedMethods())
                .containsExactly("GET", "POST", "PUT", "DELETE", "PATCH", "OPTIONS");
        assertThat(config.getAllowedHeaders())
                .containsExactly("Authorization", "Content-Type", "X-Tenant-ID");
        assertThat(config.getAllowCredentials()).isTrue();
        assertThat(config.getMaxAge()).isEqualTo(3600L);
    }

    @Test
    void requisicaoSemOriginNaoQuebra() {
        CorsConfiguration config = source().getCorsConfiguration(apiRequest(null));
        assertThat(config).isNotNull();
        assertThat(config.getAllowedOrigins()).isNull();
    }
}
