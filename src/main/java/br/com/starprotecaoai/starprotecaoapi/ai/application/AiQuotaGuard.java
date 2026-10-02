package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.time.OffsetDateTime;

/**
 * Cost-guard de quota por tenant — o passo "quota/custo" do pipeline do {@link ToolGateway}. Conta as
 * invocações de tool do tenant numa janela deslizante (reusa a audit table {@code ai_tool_invocation}; nenhum
 * schema novo) e sinaliza estouro. Complementa o teto de rodadas POR TURNO (freio duro no GatewayToolCallback):
 * este é o teto agregado do tenant ao longo do tempo.
 *
 * <p><b>Fail-OPEN deliberado:</b> diferente das checagens de segurança (RBAC/escopo, fail-closed), a quota é
 * um guarda de custo. Um hiccup na contagem (DB) NÃO deve derrubar o assistente — loga e libera. Segurança
 * nunca depende deste guarda; o isolamento já foi garantido antes.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class AiQuotaGuard {

    /**
     * O que o usuário lê quando a quota estourou — na recusa da tool (narrada pelo modelo) e no turno cortado
     * antes do modelo. Uma constante só, para os dois caminhos não divergirem.
     */
    public static final String EXCEEDED_MESSAGE =
            "O limite de uso do assistente foi atingido. Tente novamente mais tarde.";

    private final AiToolInvocationRepository invocationRepository;

    @Value("${app.ai.quota.enabled:true}")
    private boolean enabled;

    /** Teto de invocações por tenant na janela. 0 ou negativo desliga o teto (sem limite). */
    @Value("${app.ai.quota.max-invocations-per-window:500}")
    private int maxInvocationsPerWindow;

    /** Janela deslizante do teto (default 24h). */
    @Value("${app.ai.quota.window:PT24H}")
    private Duration window;

    /**
     * @return true se o tenant JÁ atingiu o teto na janela (a invocação deve ser recusada). Fail-open:
     *         qualquer erro de contagem devolve false (não bloqueia por falha de infraestrutura).
     */
    public boolean isExceeded(AiRequestScope scope) {
        if (!enabled || maxInvocationsPerWindow <= 0) {
            return false;
        }
        try {
            OffsetDateTime since = OffsetDateTime.now().minus(window);
            long used = invocationRepository.countByTenantIdAndCreatedAtAfter(scope.tenantId(), since);
            return used >= maxInvocationsPerWindow;
        } catch (RuntimeException e) {
            // Cost-guard, não fronteira de segurança: não derruba a IA por falha na contagem.
            log.warn("Falha ao verificar quota do tenant {} — liberando (fail-open)", scope.tenantId(), e);
            return false;
        }
    }
}
