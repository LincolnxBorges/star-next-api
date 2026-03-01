package br.com.starprotecaoai.starprotecaoapi.shared.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class TenantAccessValidator {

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
}
