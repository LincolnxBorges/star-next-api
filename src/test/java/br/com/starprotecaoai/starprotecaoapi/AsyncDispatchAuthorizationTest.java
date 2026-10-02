package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import jakarta.servlet.DispatcherType;
import jakarta.servlet.RequestDispatcher;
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

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Regressão do 403 no dispatch ASYNC que quebrava o SSE do assistente de IA.
 *
 * <p>Requisição com streaming ({@link SseEmitter}) é RE-DESPACHADA pelo container ao final, com
 * {@code DispatcherType.ASYNC}. Nesse segundo dispatch o {@code SecurityContextHolderFilter} recarrega o
 * contexto do repositório (o filtro JWT, um {@code OncePerRequestFilter}, não roda de novo). Quando o filtro
 * JWT não salvava o contexto no repositório, o {@code SecurityContextHolder} chegava vazio e, como o
 * {@code AuthorizationFilter} do Spring Security 6+ filtra todos os dispatch types, o
 * {@code anyRequest().authenticated()} reprovava e estourava {@code AuthorizationDeniedException} com a
 * resposta já committed. Hoje o filtro salva o contexto e o ASYNC é reautorizado com o principal real.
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
    private static final String FAILING_SSE_PATH = "/api/v1/test-only/sse-failing";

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

        /** Stream que falha DEPOIS de começar — o caso em que o 403 original aparecia. */
        @GetMapping(value = FAILING_SSE_PATH, produces = MediaType.TEXT_EVENT_STREAM_VALUE)
        @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
        SseEmitter failingStream() throws Exception {
            SseEmitter emitter = new SseEmitter();
            emitter.send("token");
            emitter.completeWithError(new IllegalStateException("falhou no meio"));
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

        // Sem o saveContext no filtro JWT isto responde 403 (AuthorizationDeniedException).
        mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk());
    }

    /**
     * O dispatch ASYNC NÃO é liberado por tipo: ele é reautorizado com o contexto que o filtro JWT salvou no
     * repositório. Sem contexto salvo (nenhum dispatch REQUEST autenticado antes), cai no
     * {@code anyRequest().authenticated()} como qualquer outra requisição.
     */
    @Test
    void asyncDispatchWithoutASavedContextIsNotAuthorized() throws Exception {
        mockMvc.perform(get(SSE_PATH).with(req -> {
                    req.setDispatcherType(DispatcherType.ASYNC);
                    return req;
                }))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void theStreamingEndpointStillRequiresAuthentication() throws Exception {
        mockMvc.perform(get(SSE_PATH))
                .andExpect(status().isUnauthorized());
    }

    /**
     * O permitAll de ERROR vale só para o dispatch interno do container. Uma requisição de cliente chega
     * sempre como {@code DispatcherType.REQUEST} — inclusive para {@code /error} —, então continua caindo
     * no {@code anyRequest().authenticated()}. Trava o invariante de que não abrimos superfície pública.
     */
    @Test
    void theErrorEndpointIsStillProtectedAgainstDirectRequests() throws Exception {
        mockMvc.perform(get("/error"))
                .andExpect(status().isUnauthorized());
    }

    /**
     * {@code completeWithError} re-despacha em ASYNC e a exceção chega ao {@code GlobalExceptionHandler} com a
     * resposta já committed. Nem 403 (o bug original) nem um JSON 500 anexado aos frames já enviados.
     */
    @Test
    void asyncDispatchOfAFailedStreamAppendsNoJsonErrorToTheFrames() throws Exception {
        MvcResult result = mockMvc.perform(get(FAILING_SSE_PATH).header("Authorization", bearerToken()))
                .andExpect(request().asyncStarted())
                .andReturn();

        String body = mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).contains("data:token");
        assertThat(body).doesNotContain("\"status\"").doesNotContain("falhou no meio");
    }

    /**
     * O permitAll de ERROR deixa o {@code BasicErrorController} responder sem autenticação no dispatch interno.
     * Trava que essa página não vaza detalhe: sem mensagem nem stack da exceção (sem {@code server.error.*}
     * customizado, o Boot omite os dois).
     */
    @Test
    void errorDispatchDoesNotLeakExceptionDetails() throws Exception {
        String body = mockMvc.perform(get("/error").with(req -> {
                    req.setDispatcherType(DispatcherType.ERROR);
                    req.setAttribute(RequestDispatcher.ERROR_STATUS_CODE, 500);
                    req.setAttribute(RequestDispatcher.ERROR_REQUEST_URI, "/api/v1/qualquer");
                    req.setAttribute(RequestDispatcher.ERROR_EXCEPTION, new IllegalStateException("segredo interno"));
                    req.setAttribute(RequestDispatcher.ERROR_MESSAGE, "segredo interno");
                    return req;
                }))
                .andExpect(status().isInternalServerError())
                .andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("segredo interno").doesNotContain("trace").doesNotContain("IllegalStateException");
    }
}
