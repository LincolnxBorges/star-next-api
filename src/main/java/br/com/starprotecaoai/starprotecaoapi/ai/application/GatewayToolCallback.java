package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import lombok.extern.slf4j.Slf4j;
import org.springframework.ai.chat.model.ToolContext;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.ai.tool.definition.ToolDefinition;

import java.lang.reflect.RecordComponent;
import java.util.Map;
import java.util.StringJoiner;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Ponte entre o {@code ChatClient} do Spring AI e o {@link ToolGateway}. Embrulha UM {@link AiTool} num
 * {@link ToolCallback} cujo único trabalho é: ler o {@link AiRequestScope} do {@code ToolContext} e delegar
 * ao gateway. Como o ChatClient só enxerga estes callbacks (nunca a tool direta), **nenhuma tool pode
 * pular o gateway por construção** — a 20ª tool herda os invariantes da 1ª.
 *
 * <p>O escopo NUNCA vem do modelo: o modelo preenche só o {@code toolInput} (params de negócio); o escopo
 * é injetado por fora, via {@code ToolContext}, na thread do request.
 */
@Slf4j
public class GatewayToolCallback implements ToolCallback {

    private final AiTool tool;
    private final ToolGateway gateway;
    private final AiToolAuditor auditor;
    private final ToolDefinition definition;

    public GatewayToolCallback(AiTool tool, ToolGateway gateway, AiToolAuditor auditor) {
        this.tool = tool;
        this.gateway = gateway;
        this.auditor = auditor;
        this.definition = ToolDefinition.builder()
                .name(tool.spec().name())
                .description(tool.spec().description())
                .inputSchema(handSchema(tool.paramsType()))
                .build();
    }

    @Override
    public ToolDefinition getToolDefinition() {
        return definition;
    }

    /**
     * Sobrecarga sem contexto — o {@code DefaultToolCallingManager} NUNCA a usa (sempre chama a de 2 args),
     * mas ela é abstrata no contrato. Fail-closed: sem contexto ⇒ sem escopo ⇒ nunca executa.
     */
    @Override
    public String call(String toolInput) {
        log.error("Tool '{}' chamada sem ToolContext — recusada (sem escopo de segurança)", tool.spec().name());
        return REFUSAL_NO_SCOPE;
    }

    @Override
    public String call(String toolInput, ToolContext toolContext) {
        Map<String, Object> context = toolContext == null ? Map.of() : toolContext.getContext();
        if (!(context.get(AiToolContextKeys.SCOPE) instanceof AiRequestScope scope)) {
            // Bug de fiação (escopo não injetado). Não dá para auditar sem AiRequestScope (tenant_id NOT NULL);
            // log estruturado e recusa — nunca executa "sem escopo".
            log.error("Tool '{}' sem AiRequestScope no ToolContext — recusada", tool.spec().name());
            return REFUSAL_NO_SCOPE;
        }
        // Fail-closed simétrico ao escopo: sem o contador de rodadas o teto não existiria (loop sem limite).
        if (!(context.get(AiToolContextKeys.ROUNDS) instanceof AtomicInteger rounds)) {
            log.error("Tool '{}' sem contador de rodadas no ToolContext — recusada", tool.spec().name());
            return REFUSAL_NO_SCOPE;
        }
        if (rounds.incrementAndGet() > MAX_TOOL_ROUNDS) {
            // Auditar (escopo disponível; é o cenário de abuso) e ABORTAR o loop. A exceção escapa crua: o
            // DefaultToolCallingManager só captura ToolExecutionException, então qualquer RuntimeException daqui
            // derruba o turno (freio duro) — ver AiToolRoundLimitException.
            auditor.record(scope, tool.spec().name(), AiInvocationOutcome.DENIED, 0L, "teto de rodadas por turno");
            log.warn("Teto de {} rodadas de tool excedido no turno — abortando '{}'",
                    MAX_TOOL_ROUNDS, tool.spec().name());
            throw new AiToolRoundLimitException(REFUSAL_ROUND_LIMIT);
        }
        ToolResult result = gateway.invoke(scope, tool.spec().name(), toolInput);
        if (result.isSuccess()) {
            // Espelha o payload JÁ ESCOPADO para o SSE, ANTES de devolvê-lo ao modelo — assim o front recebe o
            // event 'tool' na ordem em que a tool foi chamada (card inline entre os tokens de narração).
            // Nada novo é exposto: é o mesmo dado que o modelo ia narrar. DENIED/ERROR não emitem (o modelo narra).
            if (context.get(AiToolContextKeys.EVENT_SINK) instanceof AiToolEventEmitter events) {
                emitBestEffort(events, new AiSseEvent.Tool(
                        tool.spec().name(), tool.spec().nature(), result.payloadJson()));
            }
            return result.payloadJson();
        }
        // DENIED/ERROR não viram card. Se o gateway pediu banner (quota), ele sai além da narração.
        if (result.notice() != null && context.get(AiToolContextKeys.EVENT_SINK) instanceof AiToolEventEmitter events) {
            emitBestEffort(events, new AiSseEvent.Notice(result.notice()));
        }
        // Devolve a recusa curta e genérica ao modelo (sem detalhe interno).
        return result.message() != null ? result.message() : "Ação não realizada.";
    }

    /**
     * O evento ({@code tool} ou {@code notice}) é transporte para o front; o que importa ao turno é o resultado devolvido ao modelo. Como
     * qualquer RuntimeException neste callback aborta o turno inteiro (o manager não a captura), uma falha de
     * emissão — p.ex. {@code Sinks.EmissionException} numa corrida com o fechamento do sink — vira só um WARN.
     */
    private void emitBestEffort(AiToolEventEmitter events, AiSseEvent event) {
        try {
            events.emit(event);
        } catch (RuntimeException e) {
            log.warn("Falha ao emitir o evento '{}' de '{}' para o SSE — o turno segue sem ele",
                    event.name(), tool.spec().name(), e);
        }
    }

    /**
     * Input schema gerado À MÃO a partir do record de params (todos os params atuais são campos String).
     * {@code additionalProperties:false} garante que o schema anunciado ao modelo e o mapper estrito do
     * gateway ({@code FAIL_ON_UNKNOWN_PROPERTIES}) concordem byte a byte — schema gerado por lib (Jackson 3)
     * poderia divergir do record e virar loop de recusa.
     */
    private static String handSchema(Class<?> paramsType) {
        RecordComponent[] components = paramsType.getRecordComponents();
        if (components == null) {
            throw new IllegalStateException(
                    "paramsType de tool deve ser um record: " + paramsType.getName());
        }
        StringJoiner properties = new StringJoiner(",");
        for (RecordComponent component : components) {
            // O schema à mão só sabe String; um componente de outro tipo anunciaria schema mentiroso ao
            // modelo (→ loop de recusa do mapper estrito). Fail-fast no startup, como o registry faz com nomes.
            if (component.getType() != String.class) {
                throw new IllegalStateException("Param '" + component.getName() + "' de "
                        + paramsType.getSimpleName() + " deve ser String (schema à mão só suporta String)");
            }
            properties.add("\"" + component.getName() + "\":{\"type\":\"string\"}");
        }
        return "{\"type\":\"object\",\"properties\":{" + properties + "},\"additionalProperties\":false}";
    }

    private static final int MAX_TOOL_ROUNDS = 5;
    private static final String REFUSAL_NO_SCOPE = "Ação indisponível: contexto de segurança ausente.";
    private static final String REFUSAL_ROUND_LIMIT =
            "Você atingiu o limite de ações para esta mensagem. Não chame mais tools — responda com o que já"
                    + " tem ou peça ao usuário para reformular.";
}
