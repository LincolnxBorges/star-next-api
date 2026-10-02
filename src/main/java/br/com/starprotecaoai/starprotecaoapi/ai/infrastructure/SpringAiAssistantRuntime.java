package br.com.starprotecaoai.starprotecaoapi.ai.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiQuotaGuard;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSystemPrompt;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolCallbackFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolContextKeys;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolEventEmitter;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ConversationStore;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import io.micrometer.observation.ObservationRegistry;
import lombok.extern.slf4j.Slf4j;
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
import reactor.core.publisher.Sinks;

import java.time.Duration;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Implementação do {@link AssistantRuntime} sobre o Spring AI 2.0. Monta o {@code ChatClient} uma vez,
 * aplica o system prompt guiado, injeta o escopo congelado + o contador de rodadas no {@code ToolContext} e
 * registra os callbacks embrulhados pelo gateway.
 *
 * <p><b>Freio duro de rodadas:</b> o Spring AI 2.0 não tem max-iterations; quem aborta o loop é a
 * {@link AiToolRoundLimitException} lançada crua pelo callback, que o {@code DefaultToolCallingManager} não
 * captura (só trata {@code ToolExecutionException}). O {@code rethrowExceptions} abaixo não participa desse
 * caminho hoje: é garantia para o caso de a exceção passar a chegar embrulhada numa
 * {@code ToolExecutionException}, quando o processor default a narraria ao modelo e o loop seguiria. Usa o
 * construtor de 5 args para SUBSTITUIR o {@code ToolCallingAdvisor} default (sem duplicar) pelo nosso.
 *
 * <p>Gateado por {@code @ConditionalOnExpression}: sem {@code ANTHROPIC_API_KEY}, o bean não existe.
 */
@Component
@Slf4j
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.ai.anthropic.api-key:}')")
public class SpringAiAssistantRuntime implements AssistantRuntime {

    private final ChatClient chatClient;
    private final AiToolCallbackFactory callbackFactory;
    private final ConversationStore conversationStore;
    private final AiQuotaGuard quotaGuard;

    public SpringAiAssistantRuntime(ChatModel chatModel, AiToolCallbackFactory callbackFactory,
                                    ConversationStore conversationStore, AiQuotaGuard quotaGuard) {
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
        this.quotaGuard = quotaGuard;
    }

    @Override
    public Flux<AiSseEvent> stream(AiRequestScope scope, String conversationId, String userMessage) {
        // Tenant que JÁ estourou a quota não chega ao modelo: toda tool seria recusada pelo gateway e o turno
        // só gastaria tokens para narrar a recusa. Responde direto (banner + mensagem fixa) e NÃO grava o turno
        // no histórico — ele não aconteceu. A checagem do gateway continua: a quota pode estourar no meio de um
        // turno que passou daqui. Fail-open como no gateway (falha na contagem ⇒ segue normal).
        if (quotaGuard.isExceeded(scope)) {
            log.info("Quota de IA do tenant {} excedida — turno respondido sem chamar o modelo", scope.tenantId());
            return Flux.just(
                    new AiSseEvent.Notice(AiSseEvent.NoticeCode.QUOTA_EXCEEDED),
                    new AiSseEvent.Token(AiQuotaGuard.EXCEEDED_MESSAGE),
                    new AiSseEvent.Done(conversationId));
        }

        // As tools rodam noutra thread (executor do gateway) — elas NÃO escrevem no emitter, empurram para este
        // sink. O Flux.merge abaixo drena sink+tokens serializando o onNext para o assinante único (contrato
        // Reactive Streams) ⇒ a escrita no SseEmitter sai de uma thread por vez, sem lock e sem framing corrompido.
        Sinks.Many<AiSseEvent> toolSink = Sinks.many().unicast().onBackpressureBuffer();
        // Um emissor por turno ⇒ a deduplicação de 'notice' vale para o turno, não para a conversa.
        AiToolEventEmitter events = AiToolEventEmitter.dedupingNotices(event ->
                toolSink.emitNext(event, Sinks.EmitFailureHandler.busyLooping(Duration.ofMillis(50))));

        Map<String, Object> toolContext = new HashMap<>();
        toolContext.put(AiToolContextKeys.SCOPE, scope);            // escopo congelado — nunca vai ao modelo
        toolContext.put(AiToolContextKeys.ROUNDS, new AtomicInteger()); // teto de rodadas por turno
        toolContext.put(AiToolContextKeys.EVENT_SINK, events);      // ponte dos eventos tool/notice p/ o SSE

        List<Message> history = toMessages(conversationStore.history(scope, conversationId));
        StringBuilder assistantBuffer = new StringBuilder(); // acumula a narração p/ virar histórico no fim

        Flux<AiSseEvent> tokens = chatClient.prompt()
                .system(AiSystemPrompt.GUIDED)
                .messages(history)          // turnos anteriores (efêmeros) antes da nova mensagem
                .user(userMessage)
                .toolContext(toolContext)
                .toolCallbacks(callbackFactory.callbacks())
                .stream()
                .content()
                .doOnNext(assistantBuffer::append)
                .<AiSseEvent>map(AiSseEvent.Token::new)
                // Só persiste no COMPLETE (não em erro): par (usuário, assistente) coerente na conversa efêmera.
                .doOnComplete(() -> {
                    conversationStore.append(scope, conversationId, userMessage, assistantBuffer.toString());
                    // O merge só completa quando AMBAS as fontes completam: o fim do texto é o fim do turno,
                    // logo é ele que fecha o sink (senão o stream ficaria pendurado até o timeout do SSE).
                    toolSink.tryEmitComplete();
                })
                .doOnError(toolSink::tryEmitError)
                .doOnCancel(toolSink::tryEmitComplete);

        return Flux.merge(toolSink.asFlux(), tokens)
                // 'done' só no caminho feliz (concatWith não emite se o upstream errar) — o front fixa a conversa.
                .concatWith(Flux.just(new AiSseEvent.Done(conversationId)));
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
