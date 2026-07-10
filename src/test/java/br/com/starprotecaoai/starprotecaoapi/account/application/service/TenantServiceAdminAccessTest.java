package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.TenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyBoolean;
import static org.mockito.Mockito.*;

/**
 * Garante que as rotas de PLATFORM_ADMIN (AdminTenantController) enxergam tenants desativados:
 * adminGetById/adminDelete usam findById (sem o filtro active=true), diferente das rotas de
 * tenant-user (getById/delete), que mantêm o filtro.
 */
@ExtendWith(MockitoExtension.class)
class TenantServiceAdminAccessTest {

    @Mock TenantRepository tenantRepository;

    @InjectMocks TenantService service;

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void adminGetByIdReturnsInactiveTenantWithoutActiveFilter() {
        Tenant inactive = mock(Tenant.class);
        when(inactive.isActive()).thenReturn(false);
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(inactive));

        TenantResponse response = service.adminGetById(tenantId);

        assertFalse(response.active());
        verify(tenantRepository).findById(tenantId);
        verify(tenantRepository, never()).findByIdAndActive(any(), anyBoolean());
    }

    @Test
    void adminDeleteIsIdempotentOnInactiveTenant() {
        Tenant inactive = mock(Tenant.class);
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(inactive));

        service.adminDelete(tenantId);

        verify(inactive).setActive(false);
        verify(tenantRepository).save(inactive);
        verify(tenantRepository, never()).findByIdAndActive(any(), anyBoolean());
    }
}
