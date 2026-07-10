package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * Registrar o Flow sem a WABA configurada é erro de entrada do usuário → 400 (IllegalArgumentException),
 * não 409/500.
 */
@ExtendWith(MockitoExtension.class)
class TenantServiceRegisterFlowTest {

    @Mock TenantRepository tenantRepository;

    @InjectMocks TenantService service;

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void registerFlowWithoutWabaIsBadRequest() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getWhatsappWabaId()).thenReturn(null);
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(tenant));

        assertThatThrownBy(() -> service.registerWhatsAppFlow(tenantId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whatsappWabaId");
    }
}
