package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiQuotaGuard;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Cost-guard de quota por tenant: conta na janela e sinaliza estouro; desligável; fail-open em erro de contagem.
 */
@ExtendWith(MockitoExtension.class)
class AiQuotaGuardTest {

    @Mock AiToolInvocationRepository invocationRepository;

    private static final UUID TENANT = UUID.randomUUID();

    private AiQuotaGuard guard(boolean enabled, int max) {
        AiQuotaGuard g = new AiQuotaGuard(invocationRepository);
        ReflectionTestUtils.setField(g, "enabled", enabled);
        ReflectionTestUtils.setField(g, "maxInvocationsPerWindow", max);
        ReflectionTestUtils.setField(g, "window", Duration.ofHours(24));
        return g;
    }

    private AiRequestScope scope() {
        return new AiRequestScope(TENANT, UUID.randomUUID(), ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);
    }

    @Test
    void abaixoDoTetoNaoExcede() {
        when(invocationRepository.countByTenantIdAndCreatedAtAfter(eq(TENANT), any(OffsetDateTime.class)))
                .thenReturn(499L);
        assertThat(guard(true, 500).isExceeded(scope())).isFalse();
    }

    @Test
    void noTetoExcede() {
        when(invocationRepository.countByTenantIdAndCreatedAtAfter(eq(TENANT), any(OffsetDateTime.class)))
                .thenReturn(500L);
        assertThat(guard(true, 500).isExceeded(scope())).isTrue();
    }

    @Test
    void desligadoNuncaExcede() {
        assertThat(guard(false, 500).isExceeded(scope())).isFalse();
    }

    @Test
    void tetoZeroDesligaLimite() {
        assertThat(guard(true, 0).isExceeded(scope())).isFalse();
    }

    @Test
    void erroDeContagemLiberaFailOpen() {
        when(invocationRepository.countByTenantIdAndCreatedAtAfter(eq(TENANT), any(OffsetDateTime.class)))
                .thenThrow(new RuntimeException("db down"));
        assertThat(guard(true, 500).isExceeded(scope())).isFalse(); // não bloqueia por falha de infra
    }
}
