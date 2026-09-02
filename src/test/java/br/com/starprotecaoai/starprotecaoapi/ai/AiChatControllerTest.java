package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.api.AiChatController;
import br.com.starprotecaoai.starprotecaoapi.ai.api.dto.AiChatRequest;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import org.junit.jupiter.api.Test;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;
import reactor.core.publisher.Flux;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Fiação do {@link AiChatController} (sem HTTP/SSE real): captura o escopo via {@link AiScopeFactory} com a
 * unidade do path e delega ao {@link AssistantRuntime} — a mecânica de streaming em si está provada em
 * {@code AiStreamingScopeSpikeTest}.
 */
class AiChatControllerTest {

    private final TenantAccessValidator tenantAccessValidator = mock(TenantAccessValidator.class);
    private final AiScopeFactory scopeFactory = mock(AiScopeFactory.class);
    private final AssistantRuntime runtime = mock(AssistantRuntime.class);
    private final AiChatController controller =
            new AiChatController(tenantAccessValidator, scopeFactory, runtime);

    @Test
    void capturaEscopoDaUnidadeDoPathEDelegaAoRuntime() {
        UUID tenantId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        CustomUserDetails user = new CustomUserDetails(
                UUID.randomUUID(), "m@x.com", "", tenantId, "MANAGER", List.of(unitId), true, false);
        AiRequestScope scope = new AiRequestScope(tenantId, unitId, ScopeKind.UNIT, user.getUserId(), "MANAGER", null);

        when(scopeFactory.capture(user, unitId, false)).thenReturn(scope);
        when(runtime.stream(scope, null, "como está meu funil?")).thenReturn(Flux.empty());

        SseEmitter emitter = controller.chat(tenantId, unitId,
                new AiChatRequest("como está meu funil?", null), user);

        assertThat(emitter).isNotNull();
        // rede canônica: valida o tenantId do path contra o JWT antes de qualquer lógica
        verify(tenantAccessValidator).validateAccess(tenantId);
        // escopo capturado com a unidade do path (nunca tenant-wide na v1) e delegado ao runtime
        verify(scopeFactory).capture(user, unitId, false);
        verify(runtime).stream(eq(scope), isNull(), eq("como está meu funil?"));
    }

    @Test
    void assinaOFluxTipadoDoRuntimeSemQuebrar() {
        // Contrato F0: o runtime devolve Token/Tool/Done — a tradução para frames SSE está provada em
        // AiChatSseMappingTest; aqui só garante que a subscrição consome os três tipos e completa.
        UUID tenantId = UUID.randomUUID();
        UUID unitId = UUID.randomUUID();
        CustomUserDetails user = new CustomUserDetails(
                UUID.randomUUID(), "m@x.com", "", tenantId, "MANAGER", List.of(unitId), true, false);
        AiRequestScope scope = new AiRequestScope(tenantId, unitId, ScopeKind.UNIT, user.getUserId(), "MANAGER", null);

        when(scopeFactory.capture(user, unitId, false)).thenReturn(scope);
        when(runtime.stream(scope, "c-1", "e aí?")).thenReturn(Flux.just(
                new AiSseEvent.Token("Seu funil "),
                new AiSseEvent.Tool("resumo_do_funil", ToolNature.READ, "{\"total\":12}"),
                new AiSseEvent.Done("c-1")));

        assertThat(controller.chat(tenantId, unitId, new AiChatRequest("e aí?", "c-1"), user)).isNotNull();
        verify(runtime).stream(scope, "c-1", "e aí?");
    }

    @Test
    void encodeTokenNaoDeixaQuebraDeLinhaCruaQuebrarOFramingSse() {
        // Token multi-linha (markdown/listas do LLM) sem encode geraria linhas sem prefixo 'data:' → stream corrompido.
        String encoded = AiChatController.encodeToken("linha1\nlinha2");

        assertThat(encoded).doesNotContain("\n");       // sem newline cru
        assertThat(encoded).startsWith("\"").endsWith("\""); // é uma string JSON (front faz JSON.parse)
        assertThat(encoded).contains("\\n");             // o newline foi escapado
    }
}
