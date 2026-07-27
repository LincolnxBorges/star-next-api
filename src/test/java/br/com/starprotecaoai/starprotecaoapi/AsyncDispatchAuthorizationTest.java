package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.util.List;
import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regressão do 403 no dispatch ASYNC que quebrava o SSE do assistente de IA.
 *
 * <p>Requisição com streaming ({@link SseEmitter}) é RE-DESPACHADA pelo container ao final, com
 * {@code DispatcherType.ASYNC}. Nesse segundo dispatch o {@code SecurityContextHolderFilter} não roda
 * (já marcou {@code FILTER_APPLIED} no request) e, como a chain é STATELESS, não há contexto para
 * recarregar — o {@code SecurityContextHolder} está vazio. Como o {@code AuthorizationFilter} do
 * Spring Security 6+ filtra todos os dispatch types por padrão, o {@code anyRequest().authenticated()}
 * reprovava e estourava {@code AuthorizationDeniedException} com a resposta já committed.
 *
 * <p>O teste usa um endpoint SSE só-de-teste porque o {@code AiChatController} é condicional à API key
 * do Anthropic — o problema é da filter chain, não do módulo de IA.
 */
@Import({TestcontainersConfiguration.class, AsyncDispatchAuthorizationTest.TestSseController.class})
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
class AsyncDispatchAuthorizationTest {

    private static final String SSE_PATH = "/api/v1/test-only/sse";

    @Autowired
    private MockMvc mockMvc;

    @Autowired
    private JwtTokenProvider jwtTokenProvider;

    @TestConfiguration
    @RestController
    static class TestSseController {

        @GetMapping(value = SSE_PATH, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
        SseEmitter stream() throws Exception {
            SseEmitter emitter = new SseEmitter();
            emitter.send("token");
            emitter.complete();
            return emitter;
        }
    }

    private String bearerToken() {
        return "Bearer " + jwtTokenProvider.generateAccessToken(
                UUID.randomUUID(), "manager@tenant.test", UUID.randomUUID(),
                "MANAGER", List.of(UUID.randomUUID()), false);
    }

    @Test
    void asyncDispatchOfAStreamingResponseIsNotDeniedAfterTheContextIsGone() throws Exception {
        MvcResult result = mockMvc.perform(get(SSE_PATH).header("Authorization", bearerToken()))
                .andExpect(request().asyncStarted())
                .andExpect(status().isOk())
                .andReturn();

        // Sem o permitAll de DispatcherType.ASYNC isto responde 403 (AuthorizationDeniedException).
        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk());
    }

    @Test
    void theStreamingEndpointStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get(SSE_PATH))
                .andExpect(status().isUnauthorized());
    }

    /**
     * O permitAll acima vale só para os dispatches internos do container. Uma requisição de cliente chega
     * sempre como {@code DispatcherType.REQUEST} — inclusive para {@code /error} —, então continua caindo
     * no {@code anyRequest().authenticated()}. Trava o invariante de que não abrimos superfície pública.
     */
    @Test
    void theErrorEndpointIsStillProtectedAgainstDirectRequests() throws Exception {
        mockMvc.perform(get("/error"))
                .andExpect(status().isUnauthorized());
    }
}
