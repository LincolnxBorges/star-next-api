package br.com.starprotecaoai.starprotecaoapi.ai.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSystemPrompt;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolCallbackFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolContextKeys;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;
import reactor.core.publisher.Flux;

import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implementação do {@link AssistantRuntime} sobre o Spring AI 2.0. Monta o {@code ChatClient} uma vez (o
 * {@code ToolCallingAdvisor} vem auto-registrado no builder), aplica o system prompt guiado, injeta o escopo
 * congelado + o contador de rodadas no {@code ToolContext} e registra os callbacks embrulhados pelo gateway.
 *
 * <p>Gateado por {@code @ConditionalOnExpression}: sem {@code ANTHROPIC_API_KEY}, o bean não existe (nem o
 * {@code AiChatController}), e o app sobe sem o chat. Não usa {@code @ConditionalOnProperty} porque este casa
 * com string vazia — o gate precisa ser "tem texto".
 */
@Component
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.ai.anthropic.api-key:}')")
public class SpringAiAssistantRuntime implements AssistantRuntime {

    private final ChatClient chatClient;
    private final AiToolCallbackFactory callbackFactory;

    public SpringAiAssistantRuntime(ChatClient.Builder chatClientBuilder, AiToolCallbackFactory callbackFactory) {
        // O AnthropicChatModel real devolve AnthropicChatOptions (ToolCallingChatOptions) → o loop de tools
        // engata sozinho no advisor. Um ChatClient compartilhado é seguro: callbacks/toolContext são por-request.
        this.chatClient = chatClientBuilder.build();
        this.callbackFactory = callbackFactory;
    }

    @Override
    public Flux<String> stream(AiRequestScope scope, String userMessage) {
        Map<String, Object> toolContext = new HashMap<>();
        toolContext.put(AiToolContextKeys.SCOPE, scope);            // escopo congelado — nunca vai ao modelo
        toolContext.put(AiToolContextKeys.ROUNDS, new AtomicInteger()); // teto de rodadas por turno
        return chatClient.prompt()
                .system(AiSystemPrompt.GUIDED)
                .user(userMessage)
                .toolContext(toolContext)
                .toolCallbacks(callbackFactory.callbacks())
                .stream()
                .content();
    }
}
