package br.com.starprotecaoai.starprotecaoapi.shared.security;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.UUID;

@Component
@RequiredArgsConstructor
public class TenantAccessValidator {

    private final UnitRepository unitRepository;

    public void validateAccess(UUID pathTenantId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof CustomUserDetails userDetails) {
            if (userDetails.isPlatformAdmin()) {
                return;
            }
        }

        UUID jwtTenantId = TenantContextHolder.getCurrentTenant();
        if (jwtTenantId == null || !pathTenantId.equals(jwtTenantId)) {
            throw new AccessDeniedException("Tenant access denied");
        }
    }

    /**
     * Valida que a unidade do path pertence ao tenant do JWT e que o usuário tem acesso a ela.
     * Deve ser chamado por todo handler namespaced por unidade (`/tenants/{tenantId}/units/{unitId}/...`),
     * no lugar de {@link #validateAccess(UUID)}, para fechar o IDOR de {@code unitId} cross-tenant.
     *
     * <p>Regras (nesta ordem):
     * <ol>
     *   <li>{@code PLATFORM_ADMIN} cruza tenants/unidades livremente.</li>
     *   <li>O tenant do path deve bater com o do JWT (via {@link #validateAccess(UUID)}).</li>
     *   <li>A unidade do path deve pertencer àquele tenant ({@code Unit.tenant.id == pathTenantId}).</li>
     *   <li>Roles escopadas por unidade ({@code MANAGER}, {@code SELLER}) só acessam unidades presentes
     *       no claim {@code unit_ids} do JWT. {@code OWNER}/{@code ADMIN} enxergam todo o tenant.</li>
     * </ol>
     */
    public void validateUnitAccess(UUID pathTenantId, UUID pathUnitId) {
        var auth = SecurityContextHolder.getContext().getAuthentication();
        CustomUserDetails userDetails =
                (auth != null && auth.getPrincipal() instanceof CustomUserDetails ud) ? ud : null;

        if (userDetails != null && userDetails.isPlatformAdmin()) {
            return;
        }

        validateAccess(pathTenantId);

        if (!unitRepository.existsByIdAndTenantId(pathUnitId, pathTenantId)) {
            throw new AccessDeniedException("Unit access denied");
        }

        if (userDetails != null && isUnitScopedRole(userDetails.getRole())) {
            List<UUID> unitIds = userDetails.getUnitIds();
            if (unitIds == null || !unitIds.contains(pathUnitId)) {
                throw new AccessDeniedException("Unit access denied");
            }
        }
    }

    private boolean isUnitScopedRole(String role) {
        return "MANAGER".equals(role) || "SELLER".equals(role);
    }
}
