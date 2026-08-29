package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.ConsentSource;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerAddressRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cobre o P0 da auditoria: o find-or-create do fluxo de cotação (usado pelo endpoint público,
 * sem autenticação) NÃO pode sobrescrever a PII de um Customer já existente.
 */
@ExtendWith(MockitoExtension.class)
class CustomerServiceFindOrCreateTest {

    @Mock private CustomerRepository customerRepository;
    @Mock private CustomerAddressRepository customerAddressRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;

    @InjectMocks private CustomerService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    private CreateCustomerRequest attackerRequest(String email) {
        return new CreateCustomerRequest(
                "Hacked", email, "00000000000", "99999999999",
                new CreateCustomerAddressRequest("00000000", "Rua Falsa", "0", null, "Bairro", "Cidade", "SP"),
                // O atacante também marca o opt-in de WhatsApp: ligar o canal de um associado existente
                // faria a operadora mandar mensagem ao telefone DELE a pedido de um estranho.
                true);
    }

    @Test
    void findOrCreate_existingCustomer_isReturnedWithoutOverwritingPii() {
        lenient().when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        lenient().when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));

        Customer existing = Customer.builder()
                .name("Maria Associada")
                .email("associado@real.com")
                .phone("11988887777")
                .cpf("12345678900")
                .build();
        when(customerRepository.findByEmailAndTenantId("associado@real.com", tenantId))
                .thenReturn(Optional.of(existing));

        CustomerResponse response = service.findOrCreateByEmail(
                tenantId, unitId, attackerRequest("associado@real.com"), ConsentSource.FUNIL_PUBLICO);

        // PII preservada — nada do request do atacante vazou para o Customer
        assertThat(response.name()).isEqualTo("Maria Associada");
        assertThat(response.phone()).isEqualTo("11988887777");
        assertThat(response.cpf()).isEqualTo("12345678900");
        assertThat(existing.getName()).isEqualTo("Maria Associada");
        assertThat(existing.getPhone()).isEqualTo("11988887777");
        // ...e o opt-in de WhatsApp do payload anônimo NÃO ligou o canal de quem já existia.
        assertThat(existing.isNotifyWhatsapp()).isFalse();
        assertThat(existing.getWhatsappOptInAt()).isNull();

        // Nunca persiste alteração do customer existente nem do seu endereço
        verify(customerRepository, never()).save(any());
        verify(customerAddressRepository, never()).save(any());
    }

    @Test
    void findOrCreate_noExistingCustomer_createsNew() {
        when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
        when(customerRepository.findByEmailAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.findByCpfAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.save(any(Customer.class))).thenAnswer(i -> i.getArgument(0));

        CustomerResponse response = service.findOrCreateByEmail(
                tenantId, unitId, attackerRequest("novo-lead@example.com"), ConsentSource.FUNIL_PUBLICO);

        assertThat(response.name()).isEqualTo("Hacked"); // é um lead novo, então usa os dados do request
        verify(customerRepository).save(any(Customer.class));
        verify(customerAddressRepository).save(any());
    }
}
