package br.com.starprotecaoai.starprotecaoapi.shared.domain;

import java.util.Objects;
import java.util.UUID;

/**
 * O recorte de registros que o solicitante enxerga — o que vai no WHERE de toda query escopada:
 * {@code sellerId} (quando presente) &gt; {@code unitId} (escopo UNIT) &gt; {@code tenantId} (escopo TENANT).
 *
 * <p><b>Deliberadamente NÃO carrega {@code userId} nem papel.</b> A decisão de autorização já foi
 * tomada na borda (o {@code @PreAuthorize} do handler e o {@code TenantAccessValidator}); daqui para
 * dentro a pergunta é só <i>quais linhas</i>, nunca <i>o que a pessoa pode fazer</i>. Um service que
 * precise do papel para decidir algo está com autorização vazando para dentro — o lugar de corrigir é
 * o controller, não este record.
 *
 * <p>Nasceu como {@code EffectiveScope}, dentro do módulo de IA, onde essa separação era obrigatória:
 * o LLM só preenche parâmetros de negócio e jamais vê identidade. Subiu para {@code shared} porque a
 * regra é a mesma no painel — e enquanto ela não tinha casa, 30 pontos do sistema a redecidiam e as
 * tools reimplementavam a aritmética dos services por não alcançarem uma interface que exigia
 * {@code CustomUserDetails}.
 *
 * <p>É montado uma vez por request, pelo {@code DataScopeResolver} (caminho REST) ou pelo
 * {@code AiScopeFactory} (caminho das tools), e passado <b>explícito</b> daí em diante — nunca por
 * ThreadLocal, que retorna null em streaming SSE e vaza cross-tenant quando "consertado" com herança
 * de thread.
 *
 * @param tenantId  operadora do solicitante — sempre obrigatório
 * @param unitId    unidade; obrigatório em {@link ScopeKind#UNIT}, sempre {@code null} em TENANT
 * @param scopeKind unidade vs. operadora inteira
 * @param sellerId  vendedor do solicitante — preenchido só quando ele é um SELLER, senão {@code null}
 */
public record DataScope(
        UUID tenantId,
        UUID unitId,
        ScopeKind scopeKind,
        UUID sellerId
) {
    public DataScope {
        Objects.requireNonNull(tenantId, "tenantId é obrigatório");
        Objects.requireNonNull(scopeKind, "scopeKind é obrigatório");
        if (scopeKind == ScopeKind.UNIT) {
            Objects.requireNonNull(unitId, "unitId é obrigatório em escopo de unidade");
        } else if (unitId != null) {
            throw new IllegalArgumentException("escopo TENANT não pode carregar unitId");
        }
    }

    /** true quando o solicitante é um SELLER — a query deve escopar ao próprio vendedor. */
    public boolean isSellerScoped() {
        return sellerId != null;
    }

    /** Escopo de uma unidade, para quem não é vendedor (OWNER/ADMIN/MANAGER). */
    public static DataScope ofUnit(UUID tenantId, UUID unitId) {
        return new DataScope(tenantId, unitId, ScopeKind.UNIT, null);
    }

    /** Escopo de um vendedor dentro de uma unidade: só os próprios registros. */
    public static DataScope ofSeller(UUID tenantId, UUID unitId, UUID sellerId) {
        return new DataScope(tenantId, unitId, ScopeKind.UNIT,
                Objects.requireNonNull(sellerId, "sellerId é obrigatório em escopo de vendedor"));
    }

    /** Visão da operadora inteira (todas as unidades) — só OWNER/ADMIN chegam aqui. */
    public static DataScope ofTenant(UUID tenantId) {
        return new DataScope(tenantId, null, ScopeKind.TENANT, null);
    }
}
