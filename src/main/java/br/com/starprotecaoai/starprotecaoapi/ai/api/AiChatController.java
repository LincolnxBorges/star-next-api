package br.com.starprotecaoai.starprotecaoapi.ai.api;

import br.com.starprotecaoai.starprotecaoapi.ai.api.dto.AiChatRequest;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.http.MediaType;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.Disposable;

import java.util.UUID;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

/**
 * Endpoint de chat do assistente, SSE (streaming token a token). Fino: captura e VALIDA o escopo na thread
 * do request (via {@link AiScopeFactory}), abre o {@link SseEmitter} e assina o {@code Flux} do runtime.
 *
 * <p>Gateado por {@code @ConditionalOnExpression(hasText api-key)}: sem chave, o controller não existe (404) —
 * o front esconde o chat. A rota é unit-scoped na v1; visão tenant-wide (OWNER/ADMIN) fica para depois.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/ai")
@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.ai.anthropic.api-key:}')")
@RequiredArgsConstructor
@Slf4j
@Tag(name = "IA", description = "Assistente operacional da operadora")
public class AiChatController {

    private static final long SSE_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(120);
    // Só serializa String de token → sem módulos. Cada token vai JSON-encodado (ver encodeToken).
    private static final ObjectMapper JSON = new ObjectMapper();

    private final TenantAccessValidator tenantAccessValidator;
    private final AiScopeFactory scopeFactory;
    private final AssistantRuntime assistantRuntime;

    @PostMapping(value = "/chat", produces = MediaType.TEXT_EVENT_STREAM_VALUE)
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Conversar com o assistente (streaming SSE)")
    public SseEmitter chat(@PathVariable UUID tenantId,
                           @PathVariable UUID unitId,
                           @Valid @RequestBody AiChatRequest request,
                           @AuthenticationPrincipal CustomUserDetails userDetails) {
        // Rede canônica da casa: todo handler namespaced valida o tenantId do path contra o JWT (rejeita URL de
        // outro tenant com 403), como em ContractController/DashboardController — antes de qualquer lógica.
        tenantAccessValidator.validateAccess(tenantId);
        // Captura na thread do request (valida acesso à unidade) e congela o escopo. A verdade do tenant vem
        // do JWT (userDetails), nunca do path.
        AiRequestScope scope = scopeFactory.capture(userDetails, unitId, false);

        SseEmitter emitter = new SseEmitter(SSE_TIMEOUT_MS);
        AtomicBoolean finished = new AtomicBoolean(false);
        Disposable subscription = assistantRuntime.stream(scope, request.conversationId(), request.message())
                .subscribe(
                        token -> sendToken(emitter, token, finished),
                        error -> finishOnce(finished, () -> emitter.completeWithError(error)),
                        () -> finishOnce(finished, emitter::complete));

        // Cliente que some não pode deixar o loop de tools rodando e gastando: descarta a subscription.
        emitter.onTimeout(() -> {
            subscription.dispose();
            finishOnce(finished, emitter::complete);
        });
        emitter.onCompletion(subscription::dispose);
        emitter.onError(err -> subscription.dispose());
        return emitter;
    }

    private void sendToken(SseEmitter emitter, String token, AtomicBoolean finished) {
        try {
            // JSON-encoda o token: um token com '\n' (markdown/listas) sem encode quebraria o framing SSE
            // (linhas sem prefixo 'data:'). O front faz JSON.parse de cada data. Ver AiChatController.encodeToken.
            emitter.send(encodeToken(token));
        } catch (Exception e) {
            finishOnce(finished, () -> emitter.completeWithError(e));
        }
    }

    /** Serializa o token como string JSON (escapa '\n' → uma linha). Público para teste isolado. */
    public static String encodeToken(String token) {
        try {
            return JSON.writeValueAsString(token);
        } catch (JsonProcessingException e) {
            return "\"\""; // token vazio seguro; nunca deixa a serialização derrubar o stream
        }
    }

    /** Garante que o emitter seja finalizado UMA vez (evita corrida timeout×erro×complete). */
    private static void finishOnce(AtomicBoolean finished, Runnable action) {
        if (finished.compareAndSet(false, true)) {
            action.run();
        }
    }
}
