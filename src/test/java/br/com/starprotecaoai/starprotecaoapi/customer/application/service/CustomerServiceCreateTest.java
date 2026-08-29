package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerAddressRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataIntegrityViolationException;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Cobre a nova semântica do CRUD create():
 * - dedup por TENANT rejeita com 409 (DataIntegrityViolationException) em vez de upsert silencioso;
 * - CPF é persistido só-dígitos (normalização), casando com o CPFValidator e o índice único.
 */
@ExtendWith(MockitoExtension.class)
class CustomerServiceCreateTest {

    @Mock private CustomerRepository customerRepository;
    @Mock private CustomerAddressRepository customerAddressRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private UnitRepository unitRepository;

    @InjectMocks private CustomerService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    private CreateCustomerRequest request(String email, String cpf) {
        return new CreateCustomerRequest(
                "João Associado", email, "(11) 98888-7777", cpf,
                new CreateCustomerAddressRequest("01234-567", "Rua A", "10", null, "Centro", "São Paulo", "SP"),
                null);
    }

    private void stubTenantAndUnit() {
        lenient().when(tenantRepository.findByIdAndActive(tenantId, true)).thenReturn(Optional.of(new Tenant()));
        lenient().when(unitRepository.findByIdAndTenantId(unitId, tenantId)).thenReturn(Optional.of(new Unit()));
    }

    @Test
    void create_existingEmailInTenant_rejectedWithConflict() {
        stubTenantAndUnit();
        when(customerRepository.findByEmailAndTenantId("ja@existe.com", tenantId))
                .thenReturn(Optional.of(new Customer()));

        assertThatThrownBy(() -> service.create(tenantId, unitId, request("ja@existe.com", null)))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(customerRepository, never()).save(any());
    }

    @Test
    void create_existingCpfInTenant_rejectedWithConflict() {
        stubTenantAndUnit();
        when(customerRepository.findByEmailAndTenantId(any(), any())).thenReturn(Optional.empty());
        // CPF formatado é normalizado antes do lookup
        when(customerRepository.findByCpfAndTenantId("12345678909", tenantId))
                .thenReturn(Optional.of(new Customer()));

        assertThatThrownBy(() -> service.create(tenantId, unitId, request("novo@x.com", "123.456.789-09")))
                .isInstanceOf(DataIntegrityViolationException.class);

        verify(customerRepository, never()).save(any());
    }

    @Test
    void create_newCustomer_persistsCpfDigitsOnly() {
        stubTenantAndUnit();
        when(customerRepository.findByEmailAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.findByCpfAndTenantId(any(), any())).thenReturn(Optional.empty());
        when(customerRepository.save(any(Customer.class))).thenAnswer(i -> i.getArgument(0));
        when(customerAddressRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        CustomerResponse res = service.create(tenantId, unitId, request("novo@x.com", "123.456.789-09"));

        assertThat(res.cpf()).isEqualTo("12345678909");
    }
}
