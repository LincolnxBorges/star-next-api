package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.auth.infrastructure.JwtTokenProvider;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.request;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Caminho de ERRO do SSE do assistente, ponta a ponta pelo servlet (MockMvc + re-dispatch ASYNC).
 *
 * <p>Antes, uma falha depois do primeiro frame virava {@code completeWithError}: o container re-despachava, o
 * {@code GlobalExceptionHandler} anexava um JSON 500 cru aos frames já enviados e mandava "Unhandled exception"
 * ao Sentry a cada turno abortado. Agora o stream termina com {@code event: error} e fecha normalmente.
 */
@SpringBootTest(properties = "spring.ai.anthropic.api-key=test-key") // liga o gate do AiChatController
@AutoConfigureMockMvc
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@ExtendWith(OutputCaptureExtension.class)
class AiChatSseErrorPathTest {

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @Autowired private MockMvc mockMvc;
    @Autowired private JwtTokenProvider jwtTokenProvider;

    @MockitoBean private AssistantRuntime runtime;
    // O escopo real exige a unidade no banco; aqui o que está em teste é o transporte, não a captura.
    @MockitoBean private AiScopeFactory scopeFactory;

    @Test
    void tetoDeRodadasNoMeioDoStreamTerminaComEventErrorSemJson500(CapturedOutput output) throws Exception {
        String body = chatFailingWith(new AiToolRoundLimitException("teto"));

        assertThat(body).contains("event:token");
        assertThat(body).contains("event:error");
        assertThat(body).contains("{\"code\":\"ROUND_LIMIT\"}");
        assertThat(body).doesNotContain("\"status\":500").doesNotContain("event:done");
        // Evento de negócio (já auditado como DENIED): não é incidente.
        assertThat(output.getAll()).doesNotContain("Unhandled exception").doesNotContain("abortado por falha");
    }

    @Test
    void falhaInternaNoMeioDoStreamViraInternalELogaUmaVezForaDoHandlerGlobal(CapturedOutput output)
            throws Exception {
        String body = chatFailingWith(new IllegalStateException("provedor fora"));

        assertThat(body).contains("{\"code\":\"INTERNAL\"}");
        assertThat(body).doesNotContain("\"status\":500").doesNotContain("provedor fora");
        assertThat(output.getAll()).contains("Turno do assistente abortado por falha no stream");
        assertThat(output.getAll()).doesNotContain("Unhandled exception");
    }

    /** Um token, e então a falha — DEPOIS de a resposta ter sido committed, que é o caso real. */
    private String chatFailingWith(Throwable failure) throws Exception {
        AiRequestScope scope = new AiRequestScope(tenantId, unitId, ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);
        when(scopeFactory.capture(any(), eq(unitId), anyBoolean())).thenReturn(scope);
        when(runtime.stream(eq(scope), isNull(), anyString())).thenReturn(
                Flux.<AiSseEvent>just(new AiSseEvent.Token("Seu funil "))
                        .concatWith(Flux.error(failure))
                        .delaySubscription(Duration.ofMillis(100)));

        MvcResult result = mockMvc.perform(post("/api/v1/tenants/{t}/units/{u}/ai/chat", tenantId, unitId)
                        .header("Authorization", bearerToken())
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"message\":\"como está meu funil?\"}"))
                .andExpect(request().asyncStarted())
                .andReturn();
        result.getAsyncResult(5_000);

        return mockMvc.perform(asyncDispatch(result))
                .andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private String bearerToken() {
        return "Bearer " + jwtTokenProvider.generateAccessToken(
                UUID.randomUUID(), "manager@tenant.test", tenantId, "MANAGER", List.of(unitId), false);
    }
}
