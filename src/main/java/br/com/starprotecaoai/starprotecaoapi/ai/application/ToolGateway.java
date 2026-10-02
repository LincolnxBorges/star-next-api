package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import com.fasterxml.jackson.core.JacksonException;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;

import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Future;
import java.util.concurrent.RejectedExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

/**
 * Ponto de passagem OBRIGATÓRIO e único de toda invocação de tool. Nenhuma tool cuida da própria
 * segurança: a 20ª tool herda os invariantes da 1ª por construção. Pipeline (uma vez, para todas):
 *
 * <ol>
 *   <li>catálogo fechado (tool inexistente → recusa);</li>
 *   <li>RBAC declarativo ({@code spec.allowedRoles} vs. papel do escopo congelado);</li>
 *   <li>escopo suportado ({@code spec.supportedScopes} vs. {@code scopeKind});</li>
 *   <li>desserialização ESTRITA dos params ({@code FAIL_ON_UNKNOWN_PROPERTIES} — sem contrabando de identidade);</li>
 *   <li>execução com timeout sobre o {@link br.com.starprotecaoai.starprotecaoapi.ai.domain.DataScope};</li>
 *   <li>truncamento do payload devolvido ao modelo;</li>
 *   <li>auditoria SÍNCRONA de TODA saída (SUCCESS/DENIED/ERROR) → fail-closed.</li>
 * </ol>
 *
 * O escopo é passado explícito (nunca ThreadLocal) e a tool roda num executor dedicado — a segurança
 * não depende da thread. Erros nunca vazam detalhe interno ao modelo (mensagem genérica).
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class ToolGateway {

    private final AiToolRegistry registry;
    private final AiToolAuditor auditor;
    private final AiQuotaGuard quotaGuard;
    private final ExecutorService aiToolExecutor;
    private final ObjectMapper aiStrictObjectMapper;

    /**
     * @param scope         escopo já validado e congelado na thread do request
     * @param toolName      nome da tool que o modelo pediu
     * @param rawParamsJson JSON dos parâmetros de negócio preenchidos pelo modelo (pode ser null/vazio)
     */
    public ToolResult invoke(AiRequestScope scope, String toolName, String rawParamsJson) {
        long startNanos = System.nanoTime();

        AiTool tool = registry.find(toolName).orElse(null);
        if (tool == null) {
            // Fora do catálogo → não existe. Não revela o catálogo ao modelo.
            return finish(scope, toolName, AiInvocationOutcome.ERROR, startNanos,
                    "Tool desconhecida", ToolResult.error(toolName, "Ação indisponível."));
        }

        AiToolSpec spec = tool.spec();

        if (!spec.allowsRole(scope.role())) {
            return finish(scope, toolName, AiInvocationOutcome.DENIED, startNanos,
                    "Papel " + scope.role() + " não autorizado",
                    ToolResult.denied(toolName, "Você não tem permissão para esta ação."));
        }

        if (!spec.supportsScope(scope.scopeKind())) {
            return finish(scope, toolName, AiInvocationOutcome.DENIED, startNanos,
                    "Escopo " + scope.scopeKind() + " não suportado pela tool",
                    ToolResult.denied(toolName, "Esta ação não está disponível neste escopo."));
        }

        // Quota/custo por tenant (cost-guard fail-open): teto agregado na janela, além do teto por turno.
        // Única recusa que também vira banner: as outras são pontuais (uma tool, um papel); esta trava o
        // assistente inteiro até a janela andar, e o usuário precisa ver isso fora da narração.
        if (quotaGuard.isExceeded(scope)) {
            return finish(scope, toolName, AiInvocationOutcome.DENIED, startNanos,
                    "Quota do tenant excedida na janela",
                    ToolResult.denied(toolName,
                            "O limite de uso do assistente foi atingido. Tente novamente mais tarde.",
                            AiSseEvent.NoticeCode.QUOTA_EXCEEDED));
        }

        Object params;
        try {
            String json = (rawParamsJson == null || rawParamsJson.isBlank()) ? "{}" : rawParamsJson;
            params = aiStrictObjectMapper.readValue(json, tool.paramsType());
        } catch (JacksonException e) {
            // Campo desconhecido (ex.: tentativa de injetar tenantId) ou tipo inválido.
            return finish(scope, toolName, AiInvocationOutcome.ERROR, startNanos,
                    "Params inválidos: " + e.getOriginalMessage(),
                    ToolResult.error(toolName, "Não entendi os parâmetros dessa ação."));
        }

        return execute(scope, spec, tool, params, startNanos);
    }

    private ToolResult execute(AiRequestScope scope, AiToolSpec spec, AiTool tool, Object params, long startNanos) {
        Future<Object> future = null;
        try {
            final Object finalParams = params;
            future = aiToolExecutor.submit(() -> tool.execute(scope.data(), finalParams));
            Object result = future.get(spec.timeout().toMillis(), TimeUnit.MILLISECONDS);
            String payload = truncate(aiStrictObjectMapper.writeValueAsString(result), spec.maxResultChars());
            return finish(scope, spec.name(), AiInvocationOutcome.SUCCESS, startNanos,
                    null, ToolResult.success(spec.name(), payload));
        } catch (TimeoutException e) {
            future.cancel(true);
            return finish(scope, spec.name(), AiInvocationOutcome.ERROR, startNanos,
                    "Timeout após " + spec.timeout().toMillis() + "ms",
                    ToolResult.error(spec.name(), "A ação demorou demais e foi interrompida."));
        } catch (RejectedExecutionException e) {
            return finish(scope, spec.name(), AiInvocationOutcome.ERROR, startNanos,
                    "Executor de IA saturado",
                    ToolResult.error(spec.name(), "O assistente está ocupado. Tente de novo em instantes."));
        } catch (ExecutionException e) {
            // Exceção lançada dentro da tool — fail-closed, sem vazar a causa ao modelo.
            Throwable cause = e.getCause() != null ? e.getCause() : e;
            log.warn("Tool '{}' falhou na execução", spec.name(), cause);
            return finish(scope, spec.name(), AiInvocationOutcome.ERROR, startNanos,
                    cause.getClass().getSimpleName() + ": " + cause.getMessage(),
                    ToolResult.error(spec.name(), "Não consegui completar essa ação."));
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            if (future != null) {
                future.cancel(true);
            }
            return finish(scope, spec.name(), AiInvocationOutcome.ERROR, startNanos,
                    "Interrompido", ToolResult.error(spec.name(), "Ação interrompida."));
        } catch (JacksonException e) {
            return finish(scope, spec.name(), AiInvocationOutcome.ERROR, startNanos,
                    "Falha ao serializar resultado: " + e.getOriginalMessage(),
                    ToolResult.error(spec.name(), "Não consegui preparar a resposta."));
        }
    }

    /** Audita síncrono (sempre) e devolve o resultado — ponto único de saída do gateway. */
    private ToolResult finish(AiRequestScope scope, String toolName, AiInvocationOutcome outcome,
                              long startNanos, String auditMessage, ToolResult result) {
        long durationMs = (System.nanoTime() - startNanos) / 1_000_000L;
        auditor.record(scope, toolName, outcome, durationMs, auditMessage);
        return result;
    }

    private static String truncate(String payload, int maxChars) {
        if (payload == null || payload.length() <= maxChars) {
            return payload;
        }
        // Cortar o JSON no meio produziria JSON inválido → o modelo reage de forma imprevisível.
        // Devolve um sinal VÁLIDO de truncamento; a tool deveria limitar coleções na origem.
        return "{\"truncated\":true,\"note\":\"resultado muito grande; refine o pedido (ex.: período menor)\"}";
    }
}
