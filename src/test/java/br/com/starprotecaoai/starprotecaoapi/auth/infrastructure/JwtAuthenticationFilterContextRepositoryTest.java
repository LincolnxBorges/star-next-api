package br.com.starprotecaoai.starprotecaoapi.auth.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.web.context.RequestAttributeSecurityContextRepository;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O re-despacho ASYNC do streaming (SSE) é reautorizado com o contexto que o {@link JwtAuthenticationFilter}
 * salvou no repositório — o filtro JWT não roda de novo nele, e o {@code SecurityContextHolderFilter} recarrega
 * dali.
 *
 * <p>Este teste é unitário de propósito: no MockMvc, a integração do {@code spring-security-test} propaga o
 * contexto para o dispatch ASYNC por conta própria, então o {@code AsyncDispatchAuthorizationTest} passa mesmo
 * sem o {@code saveContext} (ele protege a ligação do repositório na chain, não o salvamento). Em Tomcat, sem o
 * {@code saveContext}, o atributo da requisição fica vazio e o ASYNC volta a estourar 403.
 */
class JwtAuthenticationFilterContextRepositoryTest {

    private final RequestAttributeSecurityContextRepository repository = new RequestAttributeSecurityContextRepository();
    private JwtTokenProvider jwtTokenProvider;
    private JwtAuthenticationFilter filter;

    @BeforeEach
    void setUp() {
        JwtConfig config = new JwtConfig();
        config.setSecret("segredo-de-teste-com-pelo-menos-32-bytes-para-hs256");
        config.setAccessTokenExpiration(60_000);
        jwtTokenProvider = new JwtTokenProvider(config);
        filter = new JwtAuthenticationFilter(jwtTokenProvider, repository);
    }

    @AfterEach
    void clearContext() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void validTokenSavesTheAuthenticatedContextInTheRepository() throws Exception {
        UUID userId = UUID.randomUUID();
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/qualquer");
        request.addHeader("Authorization", "Bearer " + jwtTokenProvider.generateAccessToken(
                userId, "manager@tenant.test", UUID.randomUUID(), "MANAGER", List.of(UUID.randomUUID()), false));

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        Authentication saved = repository.loadDeferredContext(request).get().getAuthentication();
        assertThat(saved).isNotNull();
        assertThat(((CustomUserDetails) saved.getPrincipal()).getUserId()).isEqualTo(userId);
    }

    @Test
    void requestWithoutTokenSavesNothing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/qualquer");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(repository.containsContext(request)).isFalse();
    }

    @Test
    void invalidTokenSavesNothing() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/qualquer");
        request.addHeader("Authorization", "Bearer token.invalido.qualquer");

        filter.doFilter(request, new MockHttpServletResponse(), new MockFilterChain());

        assertThat(repository.containsContext(request)).isFalse();
    }
}
