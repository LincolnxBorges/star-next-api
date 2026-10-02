package br.com.starprotecaoai.starprotecaoapi.ai.api;

import br.com.starprotecaoai.starprotecaoapi.ai.api.dto.AiChatRequest;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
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
 * Endpoint de chat do assistente, SSE. Fino: captura e VALIDA o escopo na thread do request (via
 * {@link AiScopeFactory}), abre o {@link SseEmitter} e assina o {@code Flux} do runtime, traduzindo cada
 * {@link AiSseEvent} num frame SSE <b>nomeado</b> ({@code token} | {@code tool} | {@code notice} | {@code done} | {@code error}) —
 * o front roteia o render pelo campo {@code event:}.
 *
 * <p><b>Erro depois do primeiro byte nunca vira {@code completeWithError}.</b> Ao devolver o emitter, o Spring já
 * fez flush do 200 {@code text/event-stream}; um {@code completeWithError} re-despacha a requisição (ASYNC) e a
 * exceção cai no {@code GlobalExceptionHandler}, que escreveria um JSON 500 cru depois dos frames e mandaria
 * cada turno abortado ao Sentry como "Unhandled exception". Por isso toda falha do stream sai como
 * {@code event: error} com um código e o emitter fecha com {@code complete()}.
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

    /**
     * Teto de duração TOTAL do turno (não de inatividade). Dimensionado pelo pior caso legítimo: 5 rodadas de
     * tool (teto do {@code GatewayToolCallback}) × 30s (maior timeout de tool) = 150s, mais ~6 chamadas ao
     * modelo. Os 120s anteriores cortavam turnos legítimos com várias tools lentas.
     */
    static final long SSE_TIMEOUT_MS = TimeUnit.SECONDS.toMillis(300);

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
                        event -> sendEvent(emitter, event, finished),
                        error -> failStream(emitter, error, finished),
                        () -> finishOnce(finished, emitter::complete));

        // Cliente que some não pode deixar o loop de tools rodando e gastando: descarta a subscription.
        emitter.onTimeout(() -> {
            subscription.dispose();
            finishWithError(emitter, AiSseEvent.ErrorCode.TIMEOUT, finished);
        });
        emitter.onCompletion(subscription::dispose);
        emitter.onError(err -> subscription.dispose());
        return emitter;
    }

    /**
     * Escreve UM evento nomeado no stream. O {@code data()} do evento já é JSON pronto (o front faz
     * {@code JSON.parse}), por isso vai como {@code TEXT_PLAIN} — assim o Spring não o re-serializa (o que
     * viraria double-encode). O framing é seguro porque todo {@code data()} é JSON de uma linha só.
     */
    static void sendEvent(SseEmitter emitter, AiSseEvent event, AtomicBoolean finished) {
        // Um 'tool' que chegue depois de um timeout/erro daria IllegalStateException no emitter já fechado.
        if (finished.get()) {
            return;
        }
        try {
            emitter.send(SseEmitter.event()
                    .name(event.name())
                    .data(event.data(), MediaType.TEXT_PLAIN));
        } catch (Exception e) {
            // Escrita falhou = cliente desconectou (ou o emitter já fechou). Não há para quem mandar 'error', e
            // não é falha do servidor: fecha em silêncio. O onCompletion descarta a subscription.
            finishOnce(finished, emitter::complete);
        }
    }

    /**
     * Falha do {@code Flux} do runtime → {@code event: error} + {@code complete()}. O teto de rodadas é evento
     * de negócio (já auditado como DENIED e logado em WARN pelo callback): não vai ao log de erro. O resto é
     * falha de verdade e é logado aqui — uma vez, com stack, sem passar pelo handler global.
     */
    static void failStream(SseEmitter emitter, Throwable error, AtomicBoolean finished) {
        AiSseEvent.ErrorCode code = isRoundLimit(error) ? AiSseEvent.ErrorCode.ROUND_LIMIT : AiSseEvent.ErrorCode.INTERNAL;
        if (code == AiSseEvent.ErrorCode.INTERNAL) {
            log.error("Turno do assistente abortado por falha no stream", error);
        }
        finishWithError(emitter, code, finished);
    }

    /** Manda o evento terminal {@code error} (best-effort) e fecha o emitter normalmente. Uma vez só. */
    static void finishWithError(SseEmitter emitter, AiSseEvent.ErrorCode code, AtomicBoolean finished) {
        finishOnce(finished, () -> {
            AiSseEvent.Error event = new AiSseEvent.Error(code);
            try {
                emitter.send(SseEmitter.event().name(event.name()).data(event.data(), MediaType.TEXT_PLAIN));
            } catch (Exception ignored) {
                // Cliente já foi embora: não há a quem avisar. Fecha mesmo assim.
            }
            emitter.complete();
        });
    }

    /** O Spring AI pode embrulhar a exceção do callback; procura o teto na cadeia de causas. */
    private static boolean isRoundLimit(Throwable error) {
        for (Throwable t = error; t != null; t = t.getCause()) {
            if (t instanceof AiToolRoundLimitException) {
                return true;
            }
            if (t.getCause() == t) {
                break;
            }
        }
        return false;
    }

    /** Serializa o token como string JSON (escapa '\n' → uma linha). Público para teste isolado. */
    public static String encodeToken(String token) {
        return new AiSseEvent.Token(token).data();
    }

    /** Garante que o emitter seja finalizado UMA vez (evita corrida timeout×erro×complete). */
    private static void finishOnce(AtomicBoolean finished, Runnable action) {
        if (finished.compareAndSet(false, true)) {
            action.run();
        }
    }
}
