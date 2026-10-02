package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.api.AiCapabilitiesController;
import br.com.starprotecaoai.starprotecaoapi.ai.api.dto.AiCapabilitiesResponse;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRegistry;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;

import java.time.Duration;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * {@code GET .../ai/capabilities}: diz se o assistente existe e quais tools o papel do JWT pode usar — sem
 * chamar o modelo. Chamada direta ao handler (como {@code AiChatControllerTest}); o RBAC é verificado sobre a
 * anotação, como em {@code NotificationControllerTest} (o standalone não roda {@code @PreAuthorize}).
 */
class AiCapabilitiesControllerTest {

    private static final Set<String> GESTAO = Set.of("OWNER", "ADMIN", "MANAGER");
    private static final Set<String> TODOS = Set.of("OWNER", "ADMIN", "MANAGER", "SELLER");

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    private final TenantAccessValidator tenantAccessValidator = mock(TenantAccessValidator.class);
    private final AiScopeFactory scopeFactory = mock(AiScopeFactory.class);
    @SuppressWarnings("unchecked")
    private final ObjectProvider<AssistantRuntime> runtimeProvider = mock(ObjectProvider.class);

    // Catálogo de mentira, em ordem: o filtro tem de preservar a ordem e cortar por papel E por escopo.
    private final AiToolRegistry registry = new AiToolRegistry(List.of(
            tool("resumo_do_funil", TODOS, Set.of(ScopeKind.UNIT)),
            tool("indice_de_sinistralidade", GESTAO, Set.of(ScopeKind.UNIT)),
            tool("so_tenant_wide", TODOS, Set.of(ScopeKind.TENANT)),
            tool("cliente_360", TODOS, Set.of(ScopeKind.UNIT))));

    private final AiCapabilitiesController controller =
            new AiCapabilitiesController(tenantAccessValidator, scopeFactory, registry, runtimeProvider);

    private static AiTool tool(String name, Set<String> roles, Set<ScopeKind> scopes) {
        AiToolSpec spec = new AiToolSpec(name, "desc", roles, scopes, ToolNature.READ, 1_000, Duration.ofSeconds(5));
        return new AiTool() {
            @Override public AiToolSpec spec() { return spec; }
            @Override public Class<?> paramsType() { return Object.class; }
            @Override public Object execute(DataScope scope, Object params) { return null; }
        };
    }

    private CustomUserDetails user(String role) {
        return new CustomUserDetails(UUID.randomUUID(), "u@x.com", "", tenantId, role, List.of(unitId), true, false);
    }

    private void captures(CustomUserDetails user, UUID sellerId) {
        when(scopeFactory.capture(user, unitId, false)).thenReturn(new AiRequestScope(
                tenantId, unitId, ScopeKind.UNIT, user.getUserId(), user.getRole(), sellerId));
    }

    private AiCapabilitiesResponse call(CustomUserDetails user) {
        return controller.capabilities(tenantId, unitId, user).getBody();
    }

    @Test
    void gestaoRecebeAsToolsDoPapelNaOrdemDoCatalogo() {
        CustomUserDetails manager = user("MANAGER");
        captures(manager, null);
        when(runtimeProvider.getIfAvailable()).thenReturn(mock(AssistantRuntime.class));

        AiCapabilitiesResponse r = call(manager);

        assertThat(r.enabled()).isTrue();
        // so_tenant_wide fica de fora: o escopo da rota é UNIT (o gateway negaria por escopo).
        assertThat(r.tools()).containsExactly("resumo_do_funil", "indice_de_sinistralidade", "cliente_360");
        verify(tenantAccessValidator).validateAccess(tenantId);
    }

    @Test
    void sellerNaoRecebeToolDeGestao() {
        CustomUserDetails seller = user("SELLER");
        captures(seller, UUID.randomUUID());
        when(runtimeProvider.getIfAvailable()).thenReturn(mock(AssistantRuntime.class));

        assertThat(call(seller).tools()).containsExactly("resumo_do_funil", "cliente_360");
    }

    @Test
    void semChaveDaAnthropicRespondeDesligadoSemTools() {
        CustomUserDetails manager = user("MANAGER");
        captures(manager, null);
        when(runtimeProvider.getIfAvailable()).thenReturn(null);

        AiCapabilitiesResponse r = call(manager);

        assertThat(r.enabled()).isFalse();
        assertThat(r.tools()).isEmpty();
        // Mesmo desligado, o acesso à unidade é validado: a rota não vira oráculo de unidade alheia.
        verify(scopeFactory).capture(manager, unitId, false);
    }

    @Test
    void tenantDivergenteDoJwtParaAntesDeResolverEscopo() {
        doThrow(new AccessDeniedException("Tenant access denied")).when(tenantAccessValidator).validateAccess(tenantId);

        assertThatThrownBy(() -> call(user("MANAGER"))).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(scopeFactory, runtimeProvider);
    }

    @Test
    void unidadeForaDoJwtVira403() {
        CustomUserDetails manager = user("MANAGER");
        when(scopeFactory.capture(any(), any(), any(Boolean.class)))
                .thenThrow(new AccessDeniedException("Unit access denied"));

        assertThatThrownBy(() -> call(manager)).isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(runtimeProvider);
    }

    @Test
    void rbacEOMesmoDoChat() throws Exception {
        PreAuthorize pre = AiCapabilitiesController.class
                .getMethod("capabilities", UUID.class, UUID.class, CustomUserDetails.class)
                .getAnnotation(PreAuthorize.class);

        assertThat(pre.value()).isEqualTo("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')");
    }
}
