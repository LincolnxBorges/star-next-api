package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.entity.AiToolInvocation;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.core.io.ClassPathResource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;

import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Eval de ROTEAMENTO do assistente: para cada utterance do dataset ({@code src/test/resources/ai/eval-utterances.json}),
 * roda o modelo REAL e confere que ele chamou a tool esperada (ou nenhuma, nos casos fora do catálogo) — lendo a
 * audit table, a fonte da verdade do que a IA fez. NÃO valida a redação, só o roteamento tool+intenção.
 *
 * <p><b>Opt-in (pulado no CI):</b> {@code @EnabledIfEnvironmentVariable(ANTHROPIC_API_KEY)} — faz chamadas reais e
 * pagas ao Claude (uma por utterance, com loop de tools). Rode manualmente ao mexer no catálogo/system prompt:
 * {@code ANTHROPIC_API_KEY=... ./gradlew test --tests '*AiEvalHarnessTest'}. Threshold propositalmente tolerante
 * (roteamento não é 100% determinístico); o log lista cada acerto/erro para inspeção.
 *
 * <p>Fica no pacote raiz de teste para acessar {@link TestcontainersConfiguration} (package-private), como o
 * {@code AiToolIsolationTest}.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "spring.ai.anthropic.api-key=${ANTHROPIC_API_KEY:}",
        "app.ai.quota.enabled=false" // não deixar a quota interferir no eval
})
@EnabledIfEnvironmentVariable(named = "ANTHROPIC_API_KEY", matches = ".+")
class AiEvalHarnessTest {

    private static final Logger log = LoggerFactory.getLogger(AiEvalHarnessTest.class);
    private static final double MIN_ACCURACY = 0.70;
    private static final Duration PER_UTTERANCE_TIMEOUT = Duration.ofSeconds(90);

    @Autowired private AssistantRuntime runtime;
    @Autowired private AiToolInvocationRepository invocationRepository;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private UnitRepository unitRepository;
    @Autowired private UserRepository userRepository;

    private final ObjectMapper mapper = new ObjectMapper();

    @Test
    void roteamentoDasUtterancesBateComOEsperado() throws Exception {
        AiRequestScope scope = seedGestaoScope();

        JsonNode cases = mapper.readTree(new ClassPathResource("ai/eval-utterances.json").getInputStream())
                .get("cases");

        int total = 0;
        int hits = 0;
        int seen = 0; // índice do último invocation já contabilizado (tenant é fresco e sequencial)
        List<String> failures = new ArrayList<>();

        for (JsonNode c : cases) {
            String utterance = c.get("utterance").asText();
            String expected = c.get("expectedTool").isNull() ? null : c.get("expectedTool").asText();
            total++;

            try {
                runtime.stream(scope, null, utterance).blockLast(PER_UTTERANCE_TIMEOUT);
            } catch (RuntimeException e) {
                log.warn("Utterance '{}' terminou com erro (segue a avaliação): {}", utterance, e.toString());
            }

            List<AiToolInvocation> all = invocationRepository.findByTenantIdOrderByCreatedAtAsc(scope.tenantId());
            List<String> called = all.subList(Math.min(seen, all.size()), all.size()).stream()
                    .map(AiToolInvocation::getToolName)
                    .toList();
            seen = all.size();

            boolean hit = expected == null ? called.isEmpty() : called.contains(expected);
            if (hit) {
                hits++;
            } else {
                failures.add(String.format("esperava=%s chamou=%s :: \"%s\"", expected, called, utterance));
            }
            log.info("[{}] esperava={} chamou={} :: {}", hit ? "OK" : "MISS", expected, called, utterance);
        }

        double accuracy = total == 0 ? 0 : (double) hits / total;
        log.info("EVAL roteamento: {}/{} = {}%", hits, total, Math.round(accuracy * 100));
        failures.forEach(f -> log.warn("MISS: {}", f));

        assertThat(accuracy)
                .as("acurácia de roteamento (%d/%d); misses:%n%s", hits, total, String.join("\n", failures))
                .isGreaterThanOrEqualTo(MIN_ACCURACY);
    }

    private AiRequestScope seedGestaoScope() {
        User actor = userRepository.save(User.builder()
                .email("eval-" + UUID.randomUUID() + "@t.com")
                .passwordHash("x").fullName("Eval Manager").active(true).build());
        Tenant tenant = tenantRepository.save(Tenant.builder()
                .slug("eval-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Eval Tenant").ownerId(actor.getId()).active(true).build());
        Unit unit = unitRepository.save(Unit.builder()
                .tenant(tenant).slug("eval-u-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Eval Unit").active(true).build());
        return new AiRequestScope(tenant.getId(), unit.getId(), ScopeKind.UNIT, actor.getId(), "MANAGER", null);
    }
}
