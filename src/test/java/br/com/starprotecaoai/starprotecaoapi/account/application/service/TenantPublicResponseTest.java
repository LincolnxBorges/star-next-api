package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.PublicTenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowTemplateService;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.when;

/**
 * Garante que os endpoints públicos por slug/domínio devolvem só branding (PublicTenantResponse) e
 * NÃO vazam PII/dados de negócio do tenant (CNPJ, e-mail, endereço, ownerId, config de WhatsApp).
 * (P1 da auditoria: /tenants/slug/** e /tenants/domain/** expunham o TenantResponse completo sem auth.)
 */
@ExtendWith(MockitoExtension.class)
class TenantPublicResponseTest {

    @Mock TenantRepository tenantRepository;
    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock WhatsAppFlowTemplateService whatsAppFlowTemplateService;

    @InjectMocks TenantService service;

    private Tenant brandingTenant() {
        Tenant tenant = org.mockito.Mockito.mock(Tenant.class);
        when(tenant.isActive()).thenReturn(true);
        when(tenant.getId()).thenReturn(UUID.randomUUID());
        when(tenant.getSlug()).thenReturn("operadora-x");
        when(tenant.getName()).thenReturn("Operadora X");
        when(tenant.getLogoUrl()).thenReturn("https://cdn/logo.png");
        when(tenant.getPrimaryColor()).thenReturn("#0055ff");
        when(tenant.getCustomDomain()).thenReturn("app.operadora-x.com");
        return tenant;
    }

    @Test
    void getBySlugReturnsBrandingOnly() {
        Tenant tenant = brandingTenant();
        when(tenantRepository.findBySlug("operadora-x")).thenReturn(Optional.of(tenant));

        PublicTenantResponse res = service.getBySlug("operadora-x");

        assertThat(res.slug()).isEqualTo("operadora-x");
        assertThat(res.name()).isEqualTo("Operadora X");
        assertThat(res.logoUrl()).isEqualTo("https://cdn/logo.png");
        assertThat(res.primaryColor()).isEqualTo("#0055ff");
        assertThat(res.customDomain()).isEqualTo("app.operadora-x.com");
    }

    @Test
    void publicResponseJsonDoesNotLeakSensitiveFields() throws Exception {
        Tenant tenant = brandingTenant();
        when(tenantRepository.findByCustomDomain("app.operadora-x.com"))
                .thenReturn(Optional.of(tenant));

        PublicTenantResponse res = service.getByDomain("app.operadora-x.com");
        String json = new ObjectMapper().writeValueAsString(res);

        // o payload público não pode carregar PII/dados de negócio nem config de WhatsApp
        assertThat(json)
                .doesNotContain("cnpj")
                .doesNotContain("ownerId")
                .doesNotContain("email")
                .doesNotContain("phone")
                .doesNotContain("address")
                .doesNotContain("whatsapp");
        // mas carrega o branding
        assertThat(json).contains("operadora-x").contains("primaryColor");
    }
}
