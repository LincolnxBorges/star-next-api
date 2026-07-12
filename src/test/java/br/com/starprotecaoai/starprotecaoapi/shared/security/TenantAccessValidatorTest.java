package br.com.starprotecaoai.starprotecaoapi.shared.security;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Cobre o Fix #1 da auditoria: validateUnitAccess deve amarrar unitId ao tenant
 * (mata IDOR cross-tenant) e restringir MANAGER/SELLER às unidades do claim unit_ids.
 */
@ExtendWith(MockitoExtension.class)
class TenantAccessValidatorTest {

    @Mock private UnitRepository unitRepository;
    @InjectMocks private TenantAccessValidator validator;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    @AfterEach
    void cleanup() {
        SecurityContextHolder.clearContext();
        TenantContextHolder.clear();
    }

    private void authenticate(String role, boolean platformAdmin, List<UUID> unitIds) {
        var principal = new CustomUserDetails(
                UUID.randomUUID(), "user@tenant.com", "hash",
                tenantId, role, unitIds, true, platformAdmin);
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken(principal, null, principal.getAuthorities()));
    }

    @Test
    void platformAdminBypassesAllChecks() {
        authenticate("PLATFORM_ADMIN", true, null);
        // sem TenantContextHolder e sem unit no banco: ainda assim passa

        assertThatCode(() -> validator.validateUnitAccess(tenantId, unitId))
                .doesNotThrowAnyException();
        verifyNoInteractions(unitRepository);
    }

    @Test
    void deniesWhenPathTenantDiffersFromJwtTenant() {
        authenticate("ADMIN", false, null);
        TenantContextHolder.setCurrentTenant(UUID.randomUUID()); // outro tenant

        assertThatThrownBy(() -> validator.validateUnitAccess(tenantId, unitId))
                .isInstanceOf(AccessDeniedException.class);
        verifyNoInteractions(unitRepository);
    }

    @Test
    void deniesWhenUnitDoesNotBelongToTenant() {
        authenticate("ADMIN", false, null);
        TenantContextHolder.setCurrentTenant(tenantId);
        when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(false);

        assertThatThrownBy(() -> validator.validateUnitAccess(tenantId, unitId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void allowsAdminForAnyUnitOfTheirTenantWithoutMembershipCheck() {
        authenticate("ADMIN", false, null); // unit_ids vazio para OWNER/ADMIN é normal
        TenantContextHolder.setCurrentTenant(tenantId);
        when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(true);

        assertThatCode(() -> validator.validateUnitAccess(tenantId, unitId))
                .doesNotThrowAnyException();
    }

    @Test
    void allowsSellerWhenUnitIsInTheirUnitIds() {
        authenticate("SELLER", false, List.of(unitId));
        TenantContextHolder.setCurrentTenant(tenantId);
        when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(true);

        assertThatCode(() -> validator.validateUnitAccess(tenantId, unitId))
                .doesNotThrowAnyException();
    }

    @Test
    void deniesSellerForSiblingUnitNotInUnitIds() {
        authenticate("SELLER", false, List.of(UUID.randomUUID())); // outra unidade
        TenantContextHolder.setCurrentTenant(tenantId);
        when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(true);

        assertThatThrownBy(() -> validator.validateUnitAccess(tenantId, unitId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void deniesManagerWithEmptyUnitIds() {
        authenticate("MANAGER", false, List.of());
        TenantContextHolder.setCurrentTenant(tenantId);
        when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(true);

        assertThatThrownBy(() -> validator.validateUnitAccess(tenantId, unitId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void plainValidateAccessStillWorksForMatchingTenant() {
        authenticate("MANAGER", false, List.of());
        TenantContextHolder.setCurrentTenant(tenantId);
        lenient().when(unitRepository.existsByIdAndTenantId(unitId, tenantId)).thenReturn(true);

        assertThatCode(() -> validator.validateAccess(tenantId))
                .doesNotThrowAnyException();
        verify(unitRepository, never()).existsByIdAndTenantId(unitId, tenantId);
    }

    // --- validateTenantWideAccess: visão sem unitId (agregados de todas as unidades) ---
    // Fecha o escalonamento em que MANAGER via o tenant inteiro omitindo unitId no dashboard.

    @Test
    void tenantWideAllowsOwner() {
        authenticate("OWNER", false, null);
        TenantContextHolder.setCurrentTenant(tenantId);

        assertThatCode(() -> validator.validateTenantWideAccess(tenantId))
                .doesNotThrowAnyException();
        verifyNoInteractions(unitRepository);
    }

    @Test
    void tenantWideAllowsAdmin() {
        authenticate("ADMIN", false, null);
        TenantContextHolder.setCurrentTenant(tenantId);

        assertThatCode(() -> validator.validateTenantWideAccess(tenantId))
                .doesNotThrowAnyException();
    }

    @Test
    void tenantWideAllowsPlatformAdminWithoutTenantContext() {
        authenticate("PLATFORM_ADMIN", true, null);
        // sem TenantContextHolder: platform admin ainda passa

        assertThatCode(() -> validator.validateTenantWideAccess(tenantId))
                .doesNotThrowAnyException();
    }

    @Test
    void tenantWideDeniesManager() {
        authenticate("MANAGER", false, List.of(unitId));
        TenantContextHolder.setCurrentTenant(tenantId);

        assertThatThrownBy(() -> validator.validateTenantWideAccess(tenantId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void tenantWideDeniesSeller() {
        authenticate("SELLER", false, List.of(unitId));
        TenantContextHolder.setCurrentTenant(tenantId);

        assertThatThrownBy(() -> validator.validateTenantWideAccess(tenantId))
                .isInstanceOf(AccessDeniedException.class);
    }

    @Test
    void tenantWideDeniesWhenPathTenantDiffersFromJwtTenant() {
        authenticate("OWNER", false, null);
        TenantContextHolder.setCurrentTenant(UUID.randomUUID()); // outro tenant

        assertThatThrownBy(() -> validator.validateTenantWideAccess(tenantId))
                .isInstanceOf(AccessDeniedException.class);
    }
}
