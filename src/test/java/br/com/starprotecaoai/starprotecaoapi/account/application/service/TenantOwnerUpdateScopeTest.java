package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowTemplateService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Regressão do descarte silencioso: o {@code PUT /api/v1/tenants/{id}} do OWNER aceitava 22 campos,
 * respondia 200 e persistia 8 — os outros 14 sumiam sem erro. A operadora trocava o próprio telefone,
 * via "salvo" e o valor voltava nulo.
 *
 * <p>Cobre também a fronteira oposta: dois campos continuam exclusivos do PLATFORM_ADMIN, e é
 * intencional.
 */
@ExtendWith(MockitoExtension.class)
class TenantOwnerUpdateScopeTest {

    @Mock private TenantRepository tenantRepository;
    @Mock private UserRepository userRepository;
    @Mock private UserTenantRoleRepository userTenantRoleRepository;
    @Mock private WhatsAppFlowTemplateService whatsAppFlowTemplateService;

    @InjectMocks private TenantService service;

    private final UUID tenantId = UUID.randomUUID();

    private Tenant existingTenant() {
        Tenant tenant = new Tenant();
        tenant.setName("Operadora");
        tenant.setCustomDomain("cliente.com.br");
        tenant.setActive(true);
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(tenant));
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(i -> i.getArgument(0));
        return tenant;
    }

    /** Um payload que exercita todos os campos de perfil de uma vez. */
    private UpdateTenantRequest fullProfile() {
        return new UpdateTenantRequest(
                "Nome Novo", "https://cdn/logo.png", "#112233",
                "outro.com.br",                       // admin-only
                "12.345.678/0001-90", "(15) 3222-1000", "contato@op.com.br",
                "Rua das Filiais", "100", "Sala 2", "Centro", "Sorocaba", "SP", "18000-000",
                "noreply@op.com.br", "Operadora",
                false,                                // admin-only
                "1234567890", "G-ABC123",
                null, null, null, null);
    }

    @Test
    void ownerUpdatePersistsTheWholeProfile() {
        Tenant tenant = existingTenant();

        service.update(tenantId, fullProfile());

        // Os 14 que eram descartados
        assertThat(tenant.getCnpj()).isEqualTo("12.345.678/0001-90");
        assertThat(tenant.getPhone()).isEqualTo("(15) 3222-1000");
        assertThat(tenant.getEmail()).isEqualTo("contato@op.com.br");
        assertThat(tenant.getAddressStreet()).isEqualTo("Rua das Filiais");
        assertThat(tenant.getAddressNumber()).isEqualTo("100");
        assertThat(tenant.getAddressComplement()).isEqualTo("Sala 2");
        assertThat(tenant.getAddressNeighborhood()).isEqualTo("Centro");
        assertThat(tenant.getAddressCity()).isEqualTo("Sorocaba");
        assertThat(tenant.getAddressState()).isEqualTo("SP");
        assertThat(tenant.getAddressCep()).isEqualTo("18000-000");
        assertThat(tenant.getEmailFromAddress()).isEqualTo("noreply@op.com.br");
        assertThat(tenant.getEmailFromName()).isEqualTo("Operadora");
        // E os que já funcionavam, para o refactor não ter regredido
        assertThat(tenant.getName()).isEqualTo("Nome Novo");
        assertThat(tenant.getMetaPixelId()).isEqualTo("1234567890");
    }

    /**
     * Domínio e {@code active} continuam fora do alcance do OWNER — trocar o domínio o tiraria do
     * próprio painel (CORS + DNS), e desativar o tenant seria auto-bloqueio irreversível.
     */
    @Test
    void ownerUpdateCannotTouchDomainOrActive() {
        Tenant tenant = existingTenant();

        service.update(tenantId, fullProfile());

        assertThat(tenant.getCustomDomain()).isEqualTo("cliente.com.br");
        assertThat(tenant.isActive()).isTrue();
    }

    /** String vazia limpa o campo — é o contrato do painel, e vale igual no caminho do OWNER. */
    @Test
    void blankClearsOptionalFields() {
        Tenant tenant = existingTenant();
        tenant.setPhone("(11) 90000-0000");

        service.update(tenantId, new UpdateTenantRequest(
                null, null, null, null, null, "   ", null,
                null, null, null, null, null, null, null, null, null,
                null, null, null, null, null, null, null));

        assertThat(tenant.getPhone()).isNull();
    }
}
