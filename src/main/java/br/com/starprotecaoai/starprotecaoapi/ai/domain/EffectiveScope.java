package br.com.starprotecaoai.starprotecaoapi.ai.domain;

import java.util.UUID;

/**
 * Escopo de dados que o gateway entrega à tool para colocar no WHERE das queries. Deliberadamente
 * NÃO carrega {@code userId}/{@code role}: a decisão de RBAC já foi tomada pelo gateway; a tool só
 * consulta dados escopados. Toda query da tool usa {@code sellerId} (quando presente) &gt; {@code unitId}
 * (escopo UNIT) &gt; {@code tenantId} (escopo TENANT).
 */
public record EffectiveScope(
        UUID tenantId,
        UUID unitId,
        ScopeKind scopeKind,
        UUID sellerId
) {
    /** true quando o solicitante é um SELLER — a query deve escopar ao próprio vendedor. */
    public boolean isSellerScoped() {
        return sellerId != null;
    }
}
