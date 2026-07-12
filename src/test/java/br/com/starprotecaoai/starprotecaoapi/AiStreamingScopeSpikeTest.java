package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolAuditor;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolContextKeys;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.GatewayToolCallback;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantContextHolder;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.client.ChatClient;
import org.springframework.ai.chat.messages.AssistantMessage;
import org.springframework.ai.chat.messages.ToolResponseMessage;
import org.springframework.ai.chat.metadata.ChatGenerationMetadata;
import org.springframework.ai.chat.model.ChatModel;
import org.springframework.ai.chat.model.ChatResponse;
import org.springframework.ai.chat.model.Generation;
import org.springframework.ai.chat.prompt.ChatOptions;
import org.springframework.ai.chat.prompt.Prompt;
import org.springframework.ai.model.tool.ToolCallingChatOptions;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Import;
import org.springframework.context.annotation.Primary;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import reactor.core.publisher.Flux;

import java.time.Duration;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * CRITÉRIO DE SAÍDA DO SPIKE P0 (Leva 2, passo 3.6). Prova, com o {@code ChatClient.Builder}
 * AUTO-CONFIGURADO do Spring AI 2.0 (defaults de produção: {@code ToolCallingAdvisor}, elegibilidade,
 * execução em {@code boundedElastic}), que o RBAC/escopo sobrevive à execução da tool DURANTE STREAMING —
 * sem gastar API da Anthropic (fake {@code ChatModel} {@code @Primary}).
 *
 * <p>Simula um {@code TenantContextHolder} "vazado" (tenant B) na thread do teste e prova que, na thread
 * onde a tool roda no stream, o escopo é o A (vindo do {@code ToolContext}, não do modelo), o ThreadLocal
 * NÃO vazou, e a execução saiu da thread do request. Falhar aqui seria o gatilho do plano B (loop direto).
 *
 * <p>Usa a fiação REAL de produção (só o provider é fake) — logo também valida que o
 * {@code ChatClient.Builder} auto-configurado de fato executa tools via streaming.
 */
@SpringBootTest(properties = "spring.ai.chat.client.enabled=true")
@Import({TestcontainersConfiguration.class, AiStreamingScopeSpikeTest.SpikeConfig.class})
@ActiveProfiles("test")
class AiStreamingScopeSpikeTest {

    @Autowired private ChatClient.Builder chatClientBuilder;
    @Autowired private ToolGateway gateway;
    @Autowired private ProbeTool probe;

    // Escopo do spike tem tenantId aleatório (sem linha em tenants) → mocka a auditoria para não bater na FK.
    @MockitoBean private AiToolAuditor auditor;

    @AfterEach
    void tearDown() {
        TenantContextHolder.clear();
        probe.reset();
    }

    @Test
    void escopoSobreviveAoStreamingViaToolContext() {
        UUID tenantA = UUID.randomUUID();
        UUID unitA = UUID.randomUUID();
        UUID tenantB = UUID.randomUUID();

        GatewayToolCallback callback = new GatewayToolCallback(probe, gateway, auditor);
        ChatClient client = chatClientBuilder.build();
        AiRequestScope scopeA = new AiRequestScope(tenantA, unitA, ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);
        String mainThread = Thread.currentThread().getName();

        TenantContextHolder.setCurrentTenant(tenantB); // se o escopo dependesse de ThreadLocal, veria B
        String content = client.prompt()
                .user("como está meu funil?")
                .toolContext(Map.of(AiToolContextKeys.SCOPE, scopeA, AiToolContextKeys.ROUNDS, new AtomicInteger()))
                .toolCallbacks(callback)
                .stream()
                .content()
                .collectList()
                .map(list -> String.join("", list))
                .block(Duration.ofSeconds(30));

        assertThat(probe.executed).as("a tool rodou via streaming").isTrue();
        assertThat(probe.seenScope.tenantId()).as("escopo veio do ToolContext, não do modelo").isEqualTo(tenantA);
        assertThat(probe.seenScope.unitId()).isEqualTo(unitA);
        assertThat(probe.seenThread).as("rodou fora da thread do request").isNotEqualTo(mainThread);
        assertThat(probe.seenThreadLocalTenant).as("ThreadLocal NÃO vazou para a thread da tool").isNull();
        assertThat(content).as("resposta final do modelo fluiu").contains("funil");
    }

    @Test
    void crossTenantNegadoEmStreamingSemExecutarTool() {
        // tool exige MANAGER; escopo é SELLER → gateway nega ANTES de executar, no meio do stream.
        GatewayToolCallback callback = new GatewayToolCallback(probe, gateway, auditor);
        ChatClient client = chatClientBuilder.build();
        AiRequestScope sellerScope = new AiRequestScope(UUID.randomUUID(), UUID.randomUUID(),
                ScopeKind.UNIT, UUID.randomUUID(), "SELLER", UUID.randomUUID());

        String content = client.prompt()
                .user("faz aí")
                .toolContext(Map.of(AiToolContextKeys.SCOPE, sellerScope, AiToolContextKeys.ROUNDS, new AtomicInteger()))
                .toolCallbacks(callback)
                .stream()
                .content()
                .collectList()
                .map(list -> String.join("", list))
                .block(Duration.ofSeconds(30));

        assertThat(probe.executed).as("tool não executa quando o gateway nega").isFalse();
        assertThat(content).as("o stream completa mesmo com a tool recusada").isNotNull();
    }

    // ------------------------------------------------------------------ beans de teste

    @TestConfiguration
    static class SpikeConfig {

        /** Fake @Primary: o ChatClient.Builder auto-configurado é montado sobre ele, não sobre a Anthropic. */
        @Bean
        @Primary
        ChatModel fakeChatModel() {
            return new FakeChatModel("probe_tool");
        }

        /** Entra no AiToolRegistry real → o gateway real consegue resolver/invocar a sonda. */
        @Bean
        ProbeTool probeTool() {
            return new ProbeTool(Set.of("MANAGER"));
        }
    }

    /** Fake ChatModel SEM loop de tools próprio: 1ª chamada pede a tool; após o resultado, responde. */
    static final class FakeChatModel implements ChatModel {
        private final String toolName;

        FakeChatModel(String toolName) {
            this.toolName = toolName;
        }

        // CRÍTICO: o ChatClient (DefaultChatClientUtils) lê getOptions() — NÃO getDefaultOptions() — para montar
        // o Prompt. Se getOptions() não devolver um ToolCallingChatOptions, os toolCallbacks são descartados em
        // silêncio e o ToolCallingAdvisor.adviseStream desiste (dois `instanceof ToolCallingChatOptions`). O
        // AnthropicChatModel real devolve AnthropicChatOptions (implements ToolCallingChatOptions) — imitamos isso.
        @Override
        public ChatOptions getOptions() {
            return ToolCallingChatOptions.builder().build();
        }

        @Override
        public ChatResponse call(Prompt prompt) {
            return respond(prompt);
        }

        @Override
        public Flux<ChatResponse> stream(Prompt prompt) {
            return Flux.just(respond(prompt));
        }

        private ChatResponse respond(Prompt prompt) {
            boolean toolAlreadyRan = prompt.getInstructions().stream()
                    .anyMatch(ToolResponseMessage.class::isInstance);
            if (toolAlreadyRan) {
                return new ChatResponse(List.of(new Generation(
                        new AssistantMessage("Seu funil está resumido acima."))));
            }
            AssistantMessage.ToolCall toolCall =
                    new AssistantMessage.ToolCall("call-1", "function", toolName, "{}");
            AssistantMessage message = AssistantMessage.builder()
                    .content("")
                    .toolCalls(List.of(toolCall))
                    .build();
            Generation generation = new Generation(message,
                    ChatGenerationMetadata.builder().finishReason("tool_use").build());
            return new ChatResponse(List.of(generation));
        }
    }

    /** Tool-sonda: registra o escopo, a thread e o estado do ThreadLocal que enxergou ao executar. */
    static final class ProbeTool implements AiTool {
        private final AiToolSpec spec;
        volatile boolean executed;
        volatile EffectiveScope seenScope;
        volatile String seenThread;
        volatile UUID seenThreadLocalTenant;

        ProbeTool(Set<String> allowedRoles) {
            this.spec = new AiToolSpec("probe_tool", "sonda de escopo", allowedRoles,
                    Set.of(ScopeKind.UNIT, ScopeKind.TENANT), ToolNature.READ, 8000, Duration.ofSeconds(10));
        }

        void reset() {
            executed = false;
            seenScope = null;
            seenThread = null;
            seenThreadLocalTenant = null;
        }

        @Override
        public AiToolSpec spec() {
            return spec;
        }

        @Override
        public Class<?> paramsType() {
            return ProbeParams.class;
        }

        @Override
        public Object execute(EffectiveScope scope, Object params) {
            executed = true;
            seenScope = scope;
            seenThread = Thread.currentThread().getName();
            seenThreadLocalTenant = TenantContextHolder.getCurrentTenant();
            return new ProbeResult(scope.tenantId().toString());
        }

        record ProbeParams() {
        }

        record ProbeResult(String tenantId) {
        }
    }
}
