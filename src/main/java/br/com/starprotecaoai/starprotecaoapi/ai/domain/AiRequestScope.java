package br.com.starprotecaoai.starprotecaoapi.ai.domain;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;

import java.util.Objects;
import java.util.UUID;

/**
 * Escopo de segurança IMUTÁVEL de uma conversa/turno de IA, capturado na thread do request pelo
 * {@code AiScopeFactory} — ANTES de qualquer stream/thread de pool — e validado contra o
 * {@code TenantAccessValidator} nesse momento. A partir daqui a identidade e o escopo estão
 * congelados e são passados explicitamente às tools (nunca via ThreadLocal, que quebra em streaming
 * SSE e vaza cross-tenant quando "consertado" com herança de thread).
 *
 * <p>É o vetor nº 1 de vazamento fechado por construção: o LLM só preenche parâmetros de negócio;
 * {@code tenantId}/{@code unitId}/{@code sellerId} vêm daqui, jamais do modelo.
 *
 * @param tenantId  tenant do solicitante (obrigatório; IA não atende usuário sem tenant)
 * @param unitId    unidade ativa — obrigatória em {@link ScopeKind#UNIT}, sempre {@code null} em TENANT
 * @param scopeKind unidade vs. tenant-wide (escolha fora do modelo)
 * @param userId    usuário autenticado (para auditoria)
 * @param role      papel do solicitante ("OWNER"/"ADMIN"/"MANAGER"/"SELLER")
 * @param sellerId  vendedor do solicitante — preenchido só quando {@code role == "SELLER"}, senão {@code null}
 */
public record AiRequestScope(
        UUID tenantId,
        UUID unitId,
        ScopeKind scopeKind,
        UUID userId,
        String role,
        UUID sellerId
) {
    public AiRequestScope {
        Objects.requireNonNull(tenantId, "tenantId é obrigatório");
        Objects.requireNonNull(scopeKind, "scopeKind é obrigatório");
        Objects.requireNonNull(role, "role é obrigatório");
        if (scopeKind == ScopeKind.UNIT) {
            Objects.requireNonNull(unitId, "unitId é obrigatório em escopo de unidade");
        } else if (unitId != null) {
            throw new IllegalArgumentException("escopo TENANT não pode carregar unitId");
        }
    }

    /** Projeção mínima entregue às tools: só os campos de escopo de dados — sem identidade nem papel. */
    public DataScope data() {
        return new DataScope(tenantId, unitId, scopeKind, sellerId);
    }
}
