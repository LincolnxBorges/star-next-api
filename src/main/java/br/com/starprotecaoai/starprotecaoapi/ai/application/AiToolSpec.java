package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;

import java.time.Duration;
import java.util.Objects;
import java.util.Set;

/**
 * Contrato de segurança DECLARATIVO de uma tool — RBAC e escopo viram dados auditáveis por grep,
 * não {@code if} espalhado. O gateway lê isto para gatear toda invocação; o mesmo {@code allowedRoles}
 * filtra os chips de sugestão no front (ninguém vê atalho que tomaria 403).
 *
 * @param name           nome único da tool no catálogo (é também o que o modelo chama)
 * @param description    descrição para o modelo entender quando usar
 * @param allowedRoles   papéis que podem invocar (ex.: {@code {"OWNER","ADMIN","MANAGER","SELLER"}})
 * @param supportedScopes escopos aceitos (UNIT e/ou TENANT)
 * @param nature         READ executa direto; DRAFT devolve ação proposta (nunca commita)
 * @param maxResultChars teto do payload serializado devolvido ao modelo (controla custo/token)
 * @param timeout        tempo máximo de execução da tool
 */
public record AiToolSpec(
        String name,
        String description,
        Set<String> allowedRoles,
        Set<ScopeKind> supportedScopes,
        ToolNature nature,
        int maxResultChars,
        Duration timeout
) {
    public AiToolSpec {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(description, "description");
        nature = Objects.requireNonNull(nature, "nature");
        if (allowedRoles == null || allowedRoles.isEmpty()) {
            throw new IllegalArgumentException("allowedRoles não pode ser vazio (fail-closed)");
        }
        if (supportedScopes == null || supportedScopes.isEmpty()) {
            throw new IllegalArgumentException("supportedScopes não pode ser vazio");
        }
        if (maxResultChars <= 0) {
            throw new IllegalArgumentException("maxResultChars deve ser positivo");
        }
        Objects.requireNonNull(timeout, "timeout");
        // Cópias imutáveis defensivas — o spec é uma constante compartilhada.
        allowedRoles = Set.copyOf(allowedRoles);
        supportedScopes = Set.copyOf(supportedScopes);
    }

    public boolean allowsRole(String role) {
        return allowedRoles.contains(role);
    }

    public boolean supportsScope(ScopeKind scopeKind) {
        return supportedScopes.contains(scopeKind);
    }
}
