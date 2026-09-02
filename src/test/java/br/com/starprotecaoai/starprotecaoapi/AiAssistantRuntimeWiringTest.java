package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.ai.infrastructure.SpringAiAssistantRuntime;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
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
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que a MONTAGEM DE PRODUÇÃO inteira do assistente assembla e funciona quando há chave: o bean
 * {@link SpringAiAssistantRuntime} (gateado por api-key) monta o {@code ChatClient} auto-configurado (advisor
 * de tools incluso), embrulha os {@link br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool}s reais
 * via {@code AiToolCallbackFactory}→{@code GatewayToolCallback}, injeta o escopo no {@code ToolContext} e
 * completa o loop em streaming. Só o provider é fake (sem gastar Anthropic).
 */
@SpringBootTest(properties = {
        "spring.ai.chat.client.enabled=true",
        "spring.ai.anthropic.api-key=test-key" // liga o gate @ConditionalOnExpression do runtime/controller
})
@Import({TestcontainersConfiguration.class, AiAssistantRuntimeWiringTest.FakeProviderConfig.class})
@ActiveProfiles("test")
class AiAssistantRuntimeWiringTest {

    @Autowired private AssistantRuntime runtime;

    // Escopo de teste com tenant aleatório → mocka a auditoria para não bater na FK de ai_tool_invocation.
    @MockitoBean private AiToolAuditor auditor;

    @Test
    void runtimeDeProducaoExecutaToolRealEmStreaming() {
        assertThat(runtime).isInstanceOf(SpringAiAssistantRuntime.class); // gate por api-key funcionou

        AiRequestScope scope = new AiRequestScope(UUID.randomUUID(), UUID.randomUUID(),
                ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);

        List<AiSseEvent> events = runtime.stream(scope, null, "como está meu funil?")
                .collectList()
                .block(Duration.ofSeconds(30));

        assertThat(events).isNotNull();
        String content = events.stream()
                .filter(AiSseEvent.Token.class::isInstance)
                .map(e -> ((AiSseEvent.Token) e).text())
                .collect(Collectors.joining());

        // O fake pede resumo_do_funil (tool real, roda contra o DB vazio → zeros) e, após o resultado, responde.
        // Se o texto final chegou, o loop de tools completou: factory→GatewayToolCallback→gateway→tool→resposta.
        assertThat(content).contains("funil resumido");

        // F0: o payload estruturado da tool também sai pelo stream (é o que o front renderiza como card).
        AiSseEvent.Tool toolEvent = events.stream()
                .filter(AiSseEvent.Tool.class::isInstance)
                .map(AiSseEvent.Tool.class::cast)
                .findFirst()
                .orElseThrow(() -> new AssertionError("nenhum evento 'tool' no stream: " + events));
        assertThat(toolEvent.tool()).isEqualTo("resumo_do_funil");
        assertThat(toolEvent.nature()).isEqualTo(ToolNature.READ);
        assertThat(toolEvent.payloadJson()).startsWith("{");
        assertThat(toolEvent.data()).contains("\"payload\":{"); // embutido verbatim, sem double-encode

        // O 'done' fecha o turno e é sempre o ÚLTIMO evento.
        assertThat(events.getLast()).isInstanceOf(AiSseEvent.Done.class);
        assertThat(events.getLast().data()).isEqualTo("{\"conversationId\":null}");
    }

    @TestConfiguration
    static class FakeProviderConfig {
        @Bean
        @Primary
        ChatModel fakeChatModel() {
            return new FunnelRequestingFakeModel();
        }
    }

    /** Fake que pede a tool REAL {@code resumo_do_funil} na 1ª volta e responde texto na 2ª. */
    static final class FunnelRequestingFakeModel implements ChatModel {
        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build(); // precisa ser ToolCallingChatOptions (senão o loop não engata)
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return respond(prompt);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(respond(prompt));
        }

        private ChatResponse respond(Prompt prompt) {
            boolean toolRan = prompt.getInstructions().stream().anyMatch(ToolResponseMessage.class::isInstance);
            if (toolRan) {
                return new ChatResponse(List.of(new Generation(new AssistantMessage("Aqui está seu funil resumido."))));
            }
            var call = new AssistantMessage.ToolCall("c1", "function", "resumo_do_funil", "{\"period\":\"mes\"}");
            var msg = AssistantMessage.builder().content("").toolCalls(List.of(call)).build();
            return new ChatResponse(List.of(new Generation(msg,
                    ChatGenerationMetadata.builder().finishReason("tool_use").build())));
        }
    }
}
