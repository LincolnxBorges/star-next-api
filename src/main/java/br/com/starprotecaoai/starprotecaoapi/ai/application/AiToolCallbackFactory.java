package br.com.starprotecaoai.starprotecaoapi.ai.application;

import lombok.RequiredArgsConstructor;
import org.springframework.ai.tool.ToolCallback;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Produz os {@link ToolCallback}s que o {@code ChatClient} enxerga: UM {@link GatewayToolCallback} por
 * {@link AiTool} do catálogo. Como o ChatClient só recebe callbacks embrulhados pelo gateway, nenhuma tool
 * chega ao modelo sem passar por RBAC/escopo/auditoria. Uma tool não registrada simplesmente não existe.
 */
@Component
@RequiredArgsConstructor
public class AiToolCallbackFactory {

    private final AiToolRegistry registry;
    private final ToolGateway gateway;
    private final AiToolAuditor auditor;

    public List<ToolCallback> callbacks() {
        return registry.all().stream()
                .map(tool -> (ToolCallback) new GatewayToolCallback(tool, gateway, auditor))
                .toList();
    }
}
