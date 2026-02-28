package br.com.starprotecaoai.starprotecaoapi.infrastructure.security;

import java.util.UUID;

public final class TenantContextHolder {

    private static final ThreadLocal<UUID> CONTEXT = new ThreadLocal<>();

    private TenantContextHolder() {}

    public static void setCurrentTenant(UUID tenantId) {
        CONTEXT.set(tenantId);
    }

    public static UUID getCurrentTenant() {
        return CONTEXT.get();
    }

    public static void clear() {
        CONTEXT.remove();
    }
}
