package br.com.starprotecaoai.starprotecaoapi.ai.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSystemPrompt;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolCallbackFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolContextKeys;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ConversationStore;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import io.micrometer.observation.ObservationRegistry;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.client.advisor.ToolCallingAdvisor;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.Message;
import org.springframework.ai.chat.messages.UserMessage;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.model.tool.DefaultToolCallingManager;
import org.springframework.ai.model.tool.ToolCallingManager;
import org.springframework.ai.tool.execution.DefaultToolExecutionExceptionProcessor;
import org.springframework.ai.tool.execution.ToolExecutionExceptionProcessor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implementação do {@link AssistantRuntime} sobre o Spring AI 2.0. Monta o {@code ChatClient} uma vez,
 * aplica o system prompt guiado, injeta o escopo congelado + o contador de rodadas no {@code ToolContext} e
 * registra os callbacks embrulhados pelo gateway.
 *
 * <p><b>Freio duro de rodadas:</b> o {@code ToolCallingManager} é configurado com
 * {@code rethrowExceptions(AiToolRoundLimitException)} — o Spring AI 2.0 não tem max-iterations e o
 * {@code alwaysThrow} default é {@code false} (exceção de tool vira texto narrado, loop continua). Ao registrar
 * só a nossa exceção de teto na lista de rethrow, ela ABORTA o loop, enquanto os demais erros de tool seguem
 * narrados normalmente. Usa o construtor de 5 args para SUBSTITUIR o {@code ToolCallingAdvisor} default (sem
 * duplicar) pelo nosso, com este manager.
 *
 * <p>Gateado por {@code @ConditionalOnExpression}: sem {@code ANTHROPIC_API_KEY}, o bean não existe.
 */
@Component
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.ai.anthropic.api-key:}')")
public class SpringAiAssistantRuntime implements AssistantRuntime {

    private final ChatClient chatClient;
    private final AiToolCallbackFactory callbackFactory;
    private final ConversationStore conversationStore;

    public SpringAiAssistantRuntime(ChatModel chatModel, AiToolCallbackFactory callbackFactory,
                                    ConversationStore conversationStore) {
        ToolExecutionExceptionProcessor rethrowRoundLimit = DefaultToolExecutionExceptionProcessor.builder()
                .rethrowExceptions(List.of(AiToolRoundLimitException.class))
                .build();
        ToolCallingManager toolCallingManager = DefaultToolCallingManager.builder()
                .toolExecutionExceptionProcessor(rethrowRoundLimit)
                .build();
        ToolCallingAdvisor.Builder<?> toolAdvisor = ToolCallingAdvisor.builder()
                .toolCallingManager(toolCallingManager);

        // ChatClient compartilhado é seguro: callbacks/toolContext são por-request. O AnthropicChatModel real
        // devolve AnthropicChatOptions (ToolCallingChatOptions) → o loop de tools engata sozinho.
        this.chatClient = ChatClient
                .builder(chatModel, ObservationRegistry.NOOP, null, null, toolAdvisor)
                .build();
        this.callbackFactory = callbackFactory;
        this.conversationStore = conversationStore;
    }

    @Override
    public Flux<String> stream(AiRequestScope scope, String conversationId, String userMessage) {
        Map<String, Object> toolContext = new HashMap<>();
        toolContext.put(AiToolContextKeys.SCOPE, scope);            // escopo congelado — nunca vai ao modelo
        toolContext.put(AiToolContextKeys.ROUNDS, new AtomicInteger()); // teto de rodadas por turno

        List<Message> history = toMessages(conversationStore.history(scope, conversationId));
        StringBuilder assistantBuffer = new StringBuilder(); // acumula a narração p/ virar histórico no fim

        return chatClient.prompt()
                .system(AiSystemPrompt.GUIDED)
                .messages(history)          // turnos anteriores (efêmeros) antes da nova mensagem
                .user(userMessage)
                .toolContext(toolContext)
                .toolCallbacks(callbackFactory.callbacks())
                .stream()
                .content()
                .doOnNext(assistantBuffer::append)
                // Só persiste no COMPLETE (não em erro): par (usuário, assistente) coerente na conversa efêmera.
                .doOnComplete(() -> conversationStore.append(
                        scope, conversationId, userMessage, assistantBuffer.toString()));
    }

    /** Turnos do store → mensagens do Spring AI (a costura com o framework mora só aqui). */
    private static List<Message> toMessages(List<ConversationStore.Turn> turns) {
        return turns.stream()
                .map(t -> (Message) (t.role() == ConversationStore.Role.USER
                        ? new UserMessage(t.content())
                        : new AssistantMessage(t.content())))
                .toList();
    }
}
