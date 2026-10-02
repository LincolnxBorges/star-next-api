package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiQuotaGuard;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRegistry;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolResult;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.function.Function;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Pipeline do {@link ToolGateway} isolado (sem DB): RBAC, escopo, desserialização estrita, timeout,
 * fail-closed e — o invariante central — auditoria SÍNCRONA de TODA saída, inclusive as barradas.
 */
class ToolGatewayTest {

    private AiToolAuditor auditor;
    private AiQuotaGuard quotaGuard;
    private ExecutorService executor;
    private ObjectMapper strictMapper;

    private static final UUID TENANT = UUID.randomUUID();
    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID USER = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        auditor = mock(AiToolAuditor.class);
        quotaGuard = mock(AiQuotaGuard.class); // default isExceeded() == false → quota não interfere aqui
        executor = Executors.newFixedThreadPool(2);
        strictMapper = new ObjectMapper()
                .registerModule(new JavaTimeModule())
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
    }

    @AfterEach
    void tearDown() {
        executor.shutdownNow();
    }

    private AiRequestScope scope(String role) {
        return new AiRequestScope(TENANT, UNIT, ScopeKind.UNIT, USER, role, null);
    }

    private ToolGateway gatewayWith(AiTool tool) {
        return new ToolGateway(new AiToolRegistry(List.of(tool)), auditor, quotaGuard, executor, strictMapper);
    }

    private void verifyAudited(AiInvocationOutcome expected) {
        ArgumentCaptor<AiInvocationOutcome> captor = ArgumentCaptor.forClass(AiInvocationOutcome.class);
        verify(auditor).record(any(), anyString(), captor.capture(), anyLong(), any());
        assertThat(captor.getValue()).isEqualTo(expected);
    }

    @Test
    void executaToolPermitidaEAuditaSuccess() {
        StubTool tool = StubTool.reading(Set.of("MANAGER"), sc -> "ok-" + sc.unitId());
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "stub", "{\"value\":\"x\"}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        assertThat(result.payloadJson()).contains(UNIT.toString());
        assertThat(tool.executed).isTrue();
        assertThat(tool.receivedScope.tenantId()).isEqualTo(TENANT);
        verifyAudited(AiInvocationOutcome.SUCCESS);
    }

    @Test
    void barraPapelNaoAutorizadoSemExecutarTool() {
        StubTool tool = StubTool.reading(Set.of("OWNER", "ADMIN"), sc -> "nunca");
        ToolResult result = gatewayWith(tool).invoke(scope("SELLER"), "stub", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.DENIED);
        assertThat(result.payloadJson()).isNull();
        assertThat(result.notice()).isNull(); // recusa de permissão é só narrada — não vira banner
        assertThat(tool.executed).isFalse();
        verifyAudited(AiInvocationOutcome.DENIED);
    }

    @Test
    void barraQuotaExcedidaSemExecutarTool() {
        StubTool tool = StubTool.reading(Set.of("MANAGER"), sc -> "nunca");
        when(quotaGuard.isExceeded(any())).thenReturn(true); // tenant estourou a janela
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "stub", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.DENIED);
        assertThat(result.notice()).isEqualTo(AiSseEvent.NoticeCode.QUOTA_EXCEEDED); // vira banner no front
        assertThat(tool.executed).isFalse();
        verifyAudited(AiInvocationOutcome.DENIED);
    }

    @Test
    void barraEscopoNaoSuportado() {
        // tool só suporta TENANT, mas o request é UNIT
        StubTool tool = new StubTool(new AiToolSpec("stub", "d", Set.of("OWNER"),
                Set.of(ScopeKind.TENANT), ToolNature.READ, 8000, Duration.ofSeconds(5)), sc -> "nunca");
        ToolResult result = gatewayWith(tool).invoke(scope("OWNER"), "stub", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.DENIED);
        assertThat(tool.executed).isFalse();
        verifyAudited(AiInvocationOutcome.DENIED);
    }

    @Test
    void toolInexistenteNoCatalogoRecusaEAudita() {
        StubTool tool = StubTool.reading(Set.of("MANAGER"), sc -> "ok");
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "nao_existe", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.ERROR);
        assertThat(tool.executed).isFalse();
        verifyAudited(AiInvocationOutcome.ERROR);
    }

    @Test
    void paramsComCampoDesconhecidoSaoRejeitados() {
        // Tentativa de contrabandear tenantId no JSON — campo desconhecido no record → ERROR, tool não roda.
        StubTool tool = StubTool.reading(Set.of("MANAGER"), sc -> "ok");
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "stub",
                "{\"value\":\"x\",\"tenantId\":\"" + UUID.randomUUID() + "\"}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.ERROR);
        assertThat(tool.executed).isFalse();
        verifyAudited(AiInvocationOutcome.ERROR);
    }

    @Test
    void excecaoNaToolViraErrorSemVazarCausa() {
        StubTool tool = StubTool.reading(Set.of("MANAGER"), sc -> {
            throw new IllegalStateException("detalhe interno sensível");
        });
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "stub", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.ERROR);
        assertThat(result.message()).doesNotContain("sensível");
        verifyAudited(AiInvocationOutcome.ERROR);
    }

    @Test
    void timeoutInterrompeEAuditaError() {
        AiToolSpec fastTimeout = new AiToolSpec("stub", "d", Set.of("MANAGER"),
                Set.of(ScopeKind.UNIT), ToolNature.READ, 8000, Duration.ofMillis(50));
        StubTool tool = new StubTool(fastTimeout, sc -> {
            try {
                Thread.sleep(1000);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            }
            return "tarde demais";
        });
        ToolResult result = gatewayWith(tool).invoke(scope("MANAGER"), "stub", "{}");

        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.ERROR);
        verifyAudited(AiInvocationOutcome.ERROR);
    }

    // --- record de params de teste: sem campo de identidade ---
    record EchoParams(String value) {
    }

    // --- Stub de tool configurável ---
    static final class StubTool implements AiTool {
        private final AiToolSpec spec;
        private final Function<DataScope, Object> behavior;
        volatile boolean executed = false;
        volatile DataScope receivedScope;

        StubTool(AiToolSpec spec, Function<DataScope, Object> behavior) {
            this.spec = spec;
            this.behavior = behavior;
        }

        static StubTool reading(Set<String> roles, Function<DataScope, Object> behavior) {
            return new StubTool(new AiToolSpec("stub", "desc", roles, Set.of(ScopeKind.UNIT, ScopeKind.TENANT),
                    ToolNature.READ, 8000, Duration.ofSeconds(5)), behavior);
        }

        @Override
        public AiToolSpec spec() {
            return spec;
        }

        @Override
        public Class<?> paramsType() {
            return EchoParams.class;
        }

        @Override
        public Object execute(DataScope scope, Object params) {
            executed = true;
            receivedScope = scope;
            return behavior.apply(scope);
        }
    }
}
