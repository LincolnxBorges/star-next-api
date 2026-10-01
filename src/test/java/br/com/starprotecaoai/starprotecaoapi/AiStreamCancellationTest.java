package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.Disposable;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;

/**
 * Cliente que some no meio de uma tool: o controller descarta a subscription ({@code onCompletion/onError →
 * dispose}). Este teste prova o que acontece do lado do runtime quando isso ocorre com uma tool em execução —
 * a tool é interrompida (não segue gastando banco/CPU), a invocação é auditada como {@code ERROR "Interrompido"}
 * e nenhum evento sai depois do cancelamento (nem {@code tool}, nem {@code done}).
 *
 * <p>Contexto próprio porque registra uma tool só-de-teste ({@code teste_lento}) no catálogo.
 */
@SpringBootTest(properties = {
        "spring.ai.chat.client.enabled=true",
        "spring.ai.anthropic.api-key=test-key"
})
@Import({TestcontainersConfiguration.class, AiStreamCancellationTest.SlowToolConfig.class})
@ActiveProfiles("test")
class AiStreamCancellationTest {

    @Autowired private AssistantRuntime runtime;
    @Autowired private SlowTool slowTool;

    @MockitoBean private AiToolAuditor auditor;

    @Test
    void cancelarNoMeioDaToolInterrompeAuditaENaoEmiteMaisNada() throws Exception {
        AiRequestScope scope = new AiRequestScope(UUID.randomUUID(), UUID.randomUUID(),
                ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);
        List<AiSseEvent> events = new CopyOnWriteArrayList<>();

        Disposable subscription = runtime.stream(scope, null, "roda a lenta").subscribe(events::add, error -> { });
        assertThat(slowTool.started.await(10, TimeUnit.SECONDS)).as("a tool começou").isTrue();

        subscription.dispose(); // = cliente desconectou

        assertThat(slowTool.interrupted.await(5, TimeUnit.SECONDS))
                .as("a tool foi interrompida em vez de rodar até o fim")
                .isTrue();
        verify(auditor, timeout(5_000)).record(any(), eq("teste_lento"), eq(AiInvocationOutcome.ERROR),
                anyLong(), eq("Interrompido"));
        assertThat(events).noneMatch(e -> e instanceof AiSseEvent.Tool || e instanceof AiSseEvent.Done);
    }

    @TestConfiguration
    static class SlowToolConfig {
        @Bean
        SlowTool slowTool() {
            return new SlowTool();
        }

        @Bean
        @Primary
        ChatModel slowToolRequestingFake() {
            return new SlowToolRequestingFake();
        }
    }

    /** Tool que dorme até ser interrompida — sinaliza quando começa e quando é interrompida. */
    static final class SlowTool implements AiTool {
        final CountDownLatch started = new CountDownLatch(1);
        final CountDownLatch interrupted = new CountDownLatch(1);

        @Override
        public AiToolSpec spec() {
            return new AiToolSpec("teste_lento", "tool lenta só de teste", Set.of("MANAGER"),
                    Set.of(ScopeKind.UNIT), ToolNature.READ, 8000, Duration.ofSeconds(20));
        }

        @Override
        public Class<?> paramsType() {
            return P.class;
        }

        @Override
        public Object execute(DataScope scope, Object params) {
            started.countDown();
            try {
                Thread.sleep(Duration.ofSeconds(20));
            } catch (InterruptedException e) {
                interrupted.countDown();
                Thread.currentThread().interrupt();
            }
            return "tarde demais";
        }

        record P() {
        }
    }

    /** Pede {@code teste_lento} na 1ª volta; não deveria haver 2ª (o turno é cancelado durante a tool). */
    static final class SlowToolRequestingFake implements ChatModel {
        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return toolCall();
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(toolCall());
        }

        private static ChatResponse toolCall() {
            var call = new AssistantMessage.ToolCall("c1", "function", "teste_lento", "{}");
            var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
            return new ChatResponse(List.of(new Generation(message,
                    ChatGenerationMetadata.builder().finishReason("tool_use").build())));
        }
    }
}
