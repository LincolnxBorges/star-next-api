package br.com.starprotecaoai.starprotecaoapi.ai.api;

import br.com.starprotecaoai.starprotecaoapi.ai.api.dto.AiCapabilitiesResponse;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiScopeFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRegistry;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;
import java.util.UUID;

/**
 * Disponibilidade do assistente — leve, sem chamar o modelo nem gastar quota. Ao contrário do
 * {@link AiChatController}, existe <b>sempre</b>: sem {@code ANTHROPIC_API_KEY} responde {@code enabled:false},
 * em vez de o front descobrir pelo 404 do {@code /chat}.
 *
 * <p>{@code enabled} é a existência do bean {@link AssistantRuntime} — a mesma condição que cria o
 * {@code /chat}, então os dois nunca discordam. {@code tools} vem do {@link AiToolRegistry} filtrado pelo
 * papel/escopo do JWT com os predicados do {@code ToolGateway}: é o que permite ao front largar o espelho manual
 * do catálogo ({@code ai-catalog.ts}).
 *
 * <p>RBAC e acesso à unidade são os do chat: o PLATFORM_ADMIN (authority só {@code ROLE_PLATFORM_ADMIN}) toma
 * 403 no {@code @PreAuthorize}, como no {@code /chat}; unidade fora do JWT → 403 na captura do escopo.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/ai")
@RequiredArgsConstructor
@Tag(name = "IA", description = "Assistente operacional da operadora")
public class AiCapabilitiesController {

    private final TenantAccessValidator tenantAccessValidator;
    private final AiScopeFactory scopeFactory;
    private final AiToolRegistry registry;
    private final ObjectProvider<AssistantRuntime> assistantRuntime;

    @GetMapping("/capabilities")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "O assistente está disponível? Quais tools este usuário pode usar?")
    public ResponseEntity<AiCapabilitiesResponse> capabilities(@PathVariable UUID tenantId,
                                                               @PathVariable UUID unitId,
                                                               @AuthenticationPrincipal CustomUserDetails userDetails) {
        tenantAccessValidator.validateAccess(tenantId);
        // Mesma captura do chat: valida o acesso à unidade e resolve o escopo (SELLER, unidade) do JWT.
        AiRequestScope scope = scopeFactory.capture(userDetails, unitId, false);
        if (assistantRuntime.getIfAvailable() == null) {
            return ResponseEntity.ok(AiCapabilitiesResponse.disabled());
        }

        List<String> tools = registry.availableTo(scope).stream()
                .map(tool -> tool.spec().name())
                .toList();
        return ResponseEntity.ok(new AiCapabilitiesResponse(true, tools));
    }
}
