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
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * O {@code custom_domain} deixou de ser dado inerte quando passou a compor a allowlist de CORS
 * ({@code TenantCorsOriginRegistry} monta {@code "https://app." + domínio}). Caixa divergente ou um
 * espaço colado no fim significam cliente com o front bloqueado e nenhuma pista óbvia no log — daí a
 * canonização acontecer na gravação, não só na leitura.
 */
@ExtendWith(MockitoExtension.class)
class TenantCustomDomainNormalizationTest {

    @Mock TenantRepository tenantRepository;
    @Mock UserRepository userRepository;
    @Mock UserTenantRoleRepository userTenantRoleRepository;
    @Mock WhatsAppFlowTemplateService whatsAppFlowTemplateService;

    @InjectMocks TenantService service;

    private final UUID tenantId = UUID.randomUUID();

    /** Nos casos de rejeição a exceção sobe antes do {@code save}, então ele é stubado à parte. */
    private Tenant givenTenant() {
        Tenant tenant = new Tenant();
        tenant.setSlug("operadora-x");
        tenant.setName("Operadora X");
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
        return tenant;
    }

    private void expectSave() {
        when(tenantRepository.save(any(Tenant.class))).thenAnswer(i -> i.getArgument(0));
    }

    private static UpdateTenantRequest withDomain(String domain) {
        return new UpdateTenantRequest(null, null, null, domain, null, null, null, null, null, null,
                null, null, null, null, null, null, null, null, null, null, null, null, null);
    }

    @Test
    void canonizaCaixaEEspacos() {
        Tenant tenant = givenTenant();
        expectSave();

        service.adminUpdate(tenantId, withDomain("  Cliente.COM.br  "));

        assertThat(tenant.getCustomDomain()).isEqualTo("cliente.com.br");
    }

    @Test
    void removeOPontoFinalDeFqdnAbsoluto() {
        Tenant tenant = givenTenant();
        expectSave();

        service.adminUpdate(tenantId, withDomain("cliente.com.br."));

        assertThat(tenant.getCustomDomain()).isEqualTo("cliente.com.br");
    }

    @Test
    void stringVaziaLimpaODominio() {
        Tenant tenant = givenTenant();
        expectSave();
        tenant.setCustomDomain("cliente.com.br");

        service.adminUpdate(tenantId, withDomain(""));

        // Contrato do painel admin: campo em branco remove o domínio.
        assertThat(tenant.getCustomDomain()).isNull();
    }

    @Test
    void virgulaEhRejeitada() {
        givenTenant();

        // O caso mais perigoso: CorsConfiguration.setAllowedOrigins quebra por vírgula internamente,
        // então um valor assim viraria DUAS origins liberadas a partir de uma única linha do banco.
        assertThatThrownBy(() -> service.adminUpdate(tenantId, withDomain("cliente.com.br,evil.com")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("inválido");
    }

    @Test
    void curingaEsquemaEPortaSaoRejeitados() {
        givenTenant();

        for (String invalido : new String[]{"*", "*.cliente.com.br", "https://cliente.com.br",
                                            "cliente.com.br:8080", "cliente.com.br/path", "sem ponto"}) {
            assertThatThrownBy(() -> service.adminUpdate(tenantId, withDomain(invalido)))
                    .as(invalido)
                    .isInstanceOf(IllegalArgumentException.class);
        }
    }
}
