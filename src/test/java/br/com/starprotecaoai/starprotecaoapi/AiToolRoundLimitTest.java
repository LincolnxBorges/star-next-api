package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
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
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * Prova o FREIO DURO do teto de rodadas: um fake que pede uma tool a CADA volta (loop infinito intencional)
 * deve ser abortado pelo teto (5 rodadas) muito antes da válvula de segurança do fake (30 voltas). Se a
 * exceção do teto algum dia virar texto narrado ao modelo (p.ex. o callback passar a embrulhá-la numa
 * {@code ToolExecutionException}), o loop continuaria e este teste chegaria à válvula — falha, sem travar.
 */
@SpringBootTest(properties = {
        "spring.ai.chat.client.enabled=true",
        "spring.ai.anthropic.api-key=test-key"
})
@Import({TestcontainersConfiguration.class, AiToolRoundLimitTest.LoopingProviderConfig.class})
@ActiveProfiles("test")
class AiToolRoundLimitTest {

    @Autowired private AssistantRuntime runtime;
    @Autowired private AlwaysToolFake fake;

    @MockitoBean private AiToolAuditor auditor;

    @Test
    void tetoDeRodadasAbortaOLoopDeTool() {
        AiRequestScope scope = new AiRequestScope(UUID.randomUUID(), UUID.randomUUID(),
                ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);

        List<AiSseEvent> delivered = new CopyOnWriteArrayList<>();
        assertThatThrownBy(() -> runtime.stream(scope, null, "fica pedindo tool")
                .doOnNext(delivered::add)
                .blockLast(Duration.ofSeconds(30)))
                .satisfiesAnyOf(
                        e -> assertThat(e).isInstanceOf(AiToolRoundLimitException.class),
                        e -> assertThat(e).hasCauseInstanceOf(AiToolRoundLimitException.class),
                        e -> assertThat(e).hasRootCauseInstanceOf(AiToolRoundLimitException.class));

        assertThat(fake.streamCalls.get())
                .as("o loop parou no teto (~6), não rodou até a válvula de segurança (30)")
                .isLessThanOrEqualTo(8);

        // O abort não engole o que já saiu: os cards das 5 rodadas permitidas chegam ao front ANTES do erro
        // (o controller então fecha com event: error ROUND_LIMIT) — e nunca um 'done'.
        assertThat(delivered).filteredOn(AiSseEvent.Tool.class::isInstance).hasSize(5);
        assertThat(delivered).noneMatch(AiSseEvent.Done.class::isInstance);
    }

    @TestConfiguration
    static class LoopingProviderConfig {
        @Bean
        @Primary
        AlwaysToolFake fakeChatModel() {
            return new AlwaysToolFake();
        }
    }

    /** Pede {@code resumo_do_funil} a cada volta; após 30 voltas devolve texto (válvula: evita hang se falhar). */
    static final class AlwaysToolFake implements ChatModel {
        final AtomicInteger streamCalls = new AtomicInteger();

        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return toolCall(0);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            int n = streamCalls.incrementAndGet();
            if (n > 30) {
                return Flux.just(new ChatResponse(List.of(new Generation(new AssistantMessage("parei")))));
            }
            return Flux.just(toolCall(n));
        }

        private ChatResponse toolCall(int n) {
            var call = new AssistantMessage.ToolCall("c" + n, "function", "resumo_do_funil", "{\"period\":\"mes\"}");
            var message = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
            return new ChatResponse(List.of(new Generation(message,
                    ChatGenerationMetadata.builder().finishReason("tool_use").build())));
        }
    }
}
