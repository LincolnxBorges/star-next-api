package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import org.springframework.stereotype.Component;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Catálogo fechado — a fonte única da verdade do módulo: o que a IA pode fazer, o que oferece e o que
 * recusa. Coleta todos os {@link AiTool} do contexto e os indexa por nome. Uma tool não registrada
 * aqui simplesmente NÃO existe (nem para jailbreak). Nomes duplicados falham o startup (fail-fast).
 */
@Component
public class AiToolRegistry {

    private final Map<String, AiTool> byName = new LinkedHashMap<>();

    public AiToolRegistry(List<AiTool> tools) {
        for (AiTool tool : tools) {
            String name = tool.spec().name();
            AiTool previous = byName.putIfAbsent(name, tool);
            if (previous != null) {
                throw new IllegalStateException(
                        "Tool de IA com nome duplicado no catálogo: '" + name + "' ("
                                + previous.getClass().getSimpleName() + " vs "
                                + tool.getClass().getSimpleName() + ")");
            }
        }
    }

    public Optional<AiTool> find(String name) {
        return Optional.ofNullable(byName.get(name));
    }

    public List<AiTool> all() {
        return List.copyOf(byName.values());
    }

    /**
     * Tools que este escopo pode invocar, na ordem do catálogo — os MESMOS predicados que o {@link ToolGateway}
     * checa antes de executar (papel, depois tipo de escopo). Quem lista por aqui nunca oferece uma tool que
     * tomaria DENIED por RBAC/escopo. A quota não entra: é estado da janela, não permissão.
     */
    public List<AiTool> availableTo(AiRequestScope scope) {
        return byName.values().stream()
                .filter(tool -> tool.spec().allowsRole(scope.role()))
                .filter(tool -> tool.spec().supportsScope(scope.scopeKind()))
                .toList();
    }
}
