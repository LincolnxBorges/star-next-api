package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolContextKeys;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolEventEmitter;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.application.GatewayToolCallback;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolResult;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ToolContext;

import java.time.Duration;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * {@link GatewayToolCallback} — a ponte ChatClient→gateway: fail-closed sem escopo e teto HARD de rodadas
 * de tool por turno (o Spring AI 2.0 não tem max-iterations; o advisor recursaria sem limite).
 */
class GatewayToolCallbackTest {

    private final ToolGateway gateway = mock(ToolGateway.class);
    private final AiToolAuditor auditor = mock(AiToolAuditor.class);
    private final GatewayToolCallback callback = new GatewayToolCallback(new StubTool(), gateway, auditor);

    private final List<AiSseEvent> emitted = new ArrayList<>();

    private ToolContext ctx(AtomicInteger rounds) {
        return ctx(rounds, null);
    }

    private ToolContext ctx(AtomicInteger rounds, AiToolEventEmitter events) {
        Map<String, Object> map = new HashMap<>();
        map.put(AiToolContextKeys.SCOPE, new AiRequestScope(
                UUID.randomUUID(), UUID.randomUUID(), ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null));
        if (rounds != null) {
            map.put(AiToolContextKeys.ROUNDS, rounds);
        }
        if (events != null) {
            map.put(AiToolContextKeys.EVENT_SINK, events);
        }
        return new ToolContext(map);
    }

    @Test
    void semToolContextRecusaSemInvocarGateway() {
        String out = callback.call("{}");
        assertThat(out).contains("indisponível");
        verify(gateway, times(0)).invoke(any(), any(), any());
    }

    @Test
    void semEscopoNoContextoRecusa() {
        String out = callback.call("{}", new ToolContext(Map.of("outra", "coisa")));
        assertThat(out).contains("indisponível");
        verify(gateway, times(0)).invoke(any(), any(), any());
    }

    @Test
    void delegaAoGatewayQuandoTemEscopo() {
        when(gateway.invoke(any(), eq("probe"), any())).thenReturn(ToolResult.success("probe", "{\"ok\":1}"));
        String out = callback.call("{}", ctx(new AtomicInteger()));
        assertThat(out).isEqualTo("{\"ok\":1}");
        verify(gateway).invoke(any(), eq("probe"), any());
    }

    @Test
    void tetoDeRodadasRecusaAlemDoLimiteSemInvocarGateway() {
        when(gateway.invoke(any(), eq("probe"), any())).thenReturn(ToolResult.success("probe", "{}"));
        AtomicInteger rounds = new AtomicInteger();
        ToolContext context = ctx(rounds);

        // 5 rodadas passam; a 6ª ABORTA (lança a exceção de teto → o manager do runtime a relança e o loop para).
        for (int i = 0; i < 5; i++) {
            assertThat(callback.call("{}", context)).isEqualTo("{}");
        }

        assertThatThrownBy(() -> callback.call("{}", context))
                .isInstanceOf(AiToolRoundLimitException.class);
        verify(gateway, times(5)).invoke(any(), eq("probe"), any());
        // a recusa por teto (cenário de abuso) é auditada, com o escopo disponível
        verify(auditor).record(any(), eq("probe"), eq(AiInvocationOutcome.DENIED), any(Long.class), any());
    }

    @Test
    void sucessoEspelhaOPayloadEstruturadoNoSink() {
        when(gateway.invoke(any(), eq("probe"), any()))
                .thenReturn(ToolResult.success("probe", "{\"total\":12}"));

        String out = callback.call("{}", ctx(new AtomicInteger(), emitted::add));

        assertThat(out).isEqualTo("{\"total\":12}"); // o modelo continua recebendo o mesmo payload
        assertThat(emitted).singleElement().isInstanceOfSatisfying(AiSseEvent.Tool.class, event -> {
            assertThat(event.tool()).isEqualTo("probe");
            assertThat(event.nature()).isEqualTo(ToolNature.READ);
            assertThat(event.payloadJson()).isEqualTo("{\"total\":12}");
        });
    }

    @Test
    void falhaAoEmitirNaoDerrubaOTurnoNemMudaOPayload() {
        // Qualquer RuntimeException neste callback aborta o turno inteiro (o manager do Spring AI não a captura).
        // O evento é transporte para o front: se a emissão falhar, o modelo ainda tem de receber o resultado.
        when(gateway.invoke(any(), eq("probe"), any()))
                .thenReturn(ToolResult.success("probe", "{\"total\":12}"));
        AiToolEventEmitter quebrado = event -> {
            throw new IllegalStateException("sink fechado");
        };

        String out = callback.call("{}", ctx(new AtomicInteger(), quebrado));

        assertThat(out).isEqualTo("{\"total\":12}");
    }

    @Test
    void recusaEErroNaoEmitemEventoDeTool() {
        // DENIED/ERROR não viram card no front — o modelo NARRA a recusa (mantém a UX guiada).
        when(gateway.invoke(any(), eq("probe"), any()))
                .thenReturn(ToolResult.denied("probe", "Você não tem permissão para esta ação."))
                .thenReturn(ToolResult.error("probe", "Não consegui completar essa ação."));
        ToolContext context = ctx(new AtomicInteger(), emitted::add);

        assertThat(callback.call("{}", context)).contains("permissão");
        assertThat(callback.call("{}", context)).contains("Não consegui");
        assertThat(emitted).isEmpty();
    }

    @Test
    void semSinkNoContextoEhNoOpSemQuebrar() {
        // Eval harness, testes e chamadas não-SSE não injetam o sink — a tool tem de rodar igual.
        when(gateway.invoke(any(), eq("probe"), any())).thenReturn(ToolResult.success("probe", "{\"ok\":1}"));

        assertThat(callback.call("{}", ctx(new AtomicInteger()))).isEqualTo("{\"ok\":1}");
        assertThat(emitted).isEmpty();
    }

    @Test
    void semContadorDeRodadasRecusaFailClosed() {
        // ROUNDS ausente ⇒ o teto não existiria; fail-closed simétrico ao escopo ausente.
        String out = callback.call("{}", ctx(null));
        assertThat(out).contains("indisponível");
        verify(gateway, times(0)).invoke(any(), any(), any());
    }

    // Stub mínimo de AiTool (params record vazio → schema à mão trivial).
    private static final class StubTool implements AiTool {
        @Override
        public AiToolSpec spec() {
            return new AiToolSpec("probe", "sonda", Set.of("MANAGER"),
                    Set.of(ScopeKind.UNIT), ToolNature.READ, 8000, Duration.ofSeconds(5));
        }

        @Override
        public Class<?> paramsType() {
            return P.class;
        }

        @Override
        public Object execute(DataScope scope, Object params) {
            return "unused"; // o gateway é mockado; nunca chega aqui
        }

        record P() {
        }
    }

    @Test
    void recusaPorQuotaEmiteNoticeEContinuaNarrada() {
        // Quota estourada vira banner no front (event: notice) E o modelo segue recebendo a recusa para narrar.
        when(gateway.invoke(any(), eq("probe"), any())).thenReturn(ToolResult.denied(
                "probe", "O limite de uso do assistente foi atingido.", AiSseEvent.NoticeCode.QUOTA_EXCEEDED));

        String out = callback.call("{}", ctx(new AtomicInteger(), emitted::add));

        assertThat(out).contains("limite de uso");
        assertThat(emitted).singleElement().isEqualTo(new AiSseEvent.Notice(AiSseEvent.NoticeCode.QUOTA_EXCEEDED));
    }

    @Test
    void falhaAoEmitirNoticeNaoDerrubaOTurno() {
        when(gateway.invoke(any(), eq("probe"), any())).thenReturn(ToolResult.denied(
                "probe", "O limite de uso do assistente foi atingido.", AiSseEvent.NoticeCode.QUOTA_EXCEEDED));
        AiToolEventEmitter quebrado = event -> {
            throw new IllegalStateException("sink fechado");
        };

        assertThat(callback.call("{}", ctx(new AtomicInteger(), quebrado))).contains("limite de uso");
    }
}
