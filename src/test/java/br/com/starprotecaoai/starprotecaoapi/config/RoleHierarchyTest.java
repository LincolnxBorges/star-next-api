package br.com.starprotecaoai.starprotecaoapi.config;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.hierarchicalroles.RoleHierarchy;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cobre o Fix #2 da auditoria: com a RoleHierarchy, ROLE_PLATFORM_ADMIN implica
 * todos os papéis de tenant, destravando o bypass cross-tenant do TenantAccessValidator
 * em todo @PreAuthorize("hasAnyRole('OWNER','ADMIN',...)").
 */
class RoleHierarchyTest {

    private final RoleHierarchy hierarchy = SecurityConfig.roleHierarchy();

    private List<String> reachableFrom(String role) {
        return hierarchy.getReachableGrantedAuthorities(List.of(new SimpleGrantedAuthority(role)))
                .stream().map(GrantedAuthority::getAuthority).toList();
    }

    @Test
    void platformAdminImpliesEveryTenantRole() {
        assertThat(reachableFrom("ROLE_PLATFORM_ADMIN"))
                .contains("ROLE_PLATFORM_ADMIN", "ROLE_OWNER", "ROLE_ADMIN", "ROLE_MANAGER", "ROLE_SELLER");
    }

    @Test
    void ownerImpliesLowerRolesButNotPlatformAdmin() {
        assertThat(reachableFrom("ROLE_OWNER"))
                .contains("ROLE_OWNER", "ROLE_ADMIN", "ROLE_MANAGER", "ROLE_SELLER")
                .doesNotContain("ROLE_PLATFORM_ADMIN");
    }

    @Test
    void sellerImpliesOnlyItself() {
        assertThat(reachableFrom("ROLE_SELLER"))
                .containsExactly("ROLE_SELLER");
    }

    @Test
    void managerDoesNotReachAdmin() {
        assertThat(reachableFrom("ROLE_MANAGER"))
                .contains("ROLE_MANAGER", "ROLE_SELLER")
                .doesNotContain("ROLE_ADMIN", "ROLE_OWNER", "ROLE_PLATFORM_ADMIN");
    }
}
