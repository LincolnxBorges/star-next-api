package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Component
public class TenantAccessValidator {

    public void validateAccess(UUID pathTenantId) {
        UUID jwtTenantId = TenantContextHolder.getCurrentTenant();
        if (jwtTenantId == null || !pathTenantId.equals(jwtTenantId)) {
            throw new AccessDeniedException("Tenant access denied");
        }
    }
}
