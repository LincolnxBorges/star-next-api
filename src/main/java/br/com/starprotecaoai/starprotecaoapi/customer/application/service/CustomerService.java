package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.CustomerAddress;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerAddressRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.*;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository customerAddressRepository;
    private final TenantRepository tenantRepository;
    private final UnitRepository unitRepository;

    @Transactional
    public CustomerResponse create(UUID tenantId, UUID unitId, CreateCustomerRequest request) {
        Tenant tenant = findTenantOrThrow(tenantId);
        Unit unit = findUnitOrThrow(unitId, tenantId);

        String email = normalizeEmail(request.email());
        String cpf = blankToNull(request.cpf());

        // Upsert: find existing customer in the same unit by email or CPF
        Optional<Customer> existing = customerRepository.findByEmailAndUnitId(email, unitId);
        if (existing.isEmpty() && cpf != null) {
            existing = customerRepository.findByCpfAndUnitId(cpf, unitId);
        }

        if (existing.isPresent()) {
            Customer customer = existing.get();
            customer.setName(request.name().trim());
            customer.setEmail(email);
            customer.setPhone(digitsOnly(request.phone()));
            customer.setCpf(cpf);
            customer = customerRepository.save(customer);
            updateMainAddress(customer, request.address());
            return toResponse(customer, findMainAddress(customer.getId()));
        }

        return insertNewCustomer(tenant, unit, email, cpf, request);
    }

    /** Cria um novo Customer com endereço principal. Compartilhado por {@link #create} e {@link #findOrCreateByEmail}. */
    private CustomerResponse insertNewCustomer(Tenant tenant, Unit unit, String email, String cpf,
                                               CreateCustomerRequest request) {
        Customer customer = Customer.builder()
                .tenant(tenant)
                .unit(unit)
                .name(request.name().trim())
                .email(email)
                .phone(digitsOnly(request.phone()))
                .cpf(cpf)
                .build();
        customer = customerRepository.save(customer);

        CustomerAddress address = buildAddress(customer, request.address(), true);
        address = customerAddressRepository.save(address);

        return toResponse(customer, address);
    }

    /**
     * Find-or-create <b>não-destrutivo</b>, usado pelo fluxo de cotação — inclusive o público (sem autenticação).
     * Se já existe um Customer na unidade (por e-mail ou CPF), retorna-o <b>sem alterar nenhum campo</b>: um lead
     * anônimo nunca sobrescreve nome/telefone/CPF/endereço de um associado existente (P0 da auditoria). Só cria um
     * novo Customer quando nenhum é encontrado. Difere de {@link #create}, que faz upsert (uso administrativo).
     */
    @Transactional
    public CustomerResponse findOrCreateByEmail(UUID tenantId, UUID unitId, CreateCustomerRequest request) {
        Tenant tenant = findTenantOrThrow(tenantId);
        Unit unit = findUnitOrThrow(unitId, tenantId);

        String email = normalizeEmail(request.email());
        String cpf = blankToNull(request.cpf());

        Optional<Customer> existing = customerRepository.findByEmailAndUnitId(email, unitId);
        if (existing.isEmpty() && cpf != null) {
            existing = customerRepository.findByCpfAndUnitId(cpf, unitId);
        }
        if (existing.isPresent()) {
            Customer customer = existing.get();
            return toResponse(customer, findMainAddress(customer.getId()));
        }

        return insertNewCustomer(tenant, unit, email, cpf, request);
    }

    @Transactional(readOnly = true)
    public CustomerResponse getById(UUID unitId, UUID customerId) {
        Customer customer = findCustomerOrThrow(customerId, unitId);
        return toResponse(customer, findMainAddress(customer.getId()));
    }

    @Transactional(readOnly = true)
    public Page<CustomerResponse> list(UUID unitId, String search, Pageable pageable) {
        Page<Customer> customers = (search != null && !search.isBlank())
                ? customerRepository.searchByUnitId(unitId, search.trim(), pageable)
                : customerRepository.findAllByUnitId(unitId, pageable);

        List<UUID> customerIds = customers.getContent().stream()
                .map(Customer::getId)
                .toList();

        Map<UUID, CustomerAddress> mainAddresses = customerAddressRepository
                .findMainAddressesByCustomerIds(customerIds)
                .stream()
                .collect(Collectors.toMap(a -> a.getCustomer().getId(), Function.identity()));

        return customers.map(c -> toResponse(c, mainAddresses.get(c.getId())));
    }

    @Transactional
    public CustomerResponse update(UUID unitId, UUID customerId, UpdateCustomerRequest request) {
        Customer customer = findCustomerOrThrow(customerId, unitId);

        if (request.name() != null) customer.setName(request.name().trim());
        if (request.email() != null) customer.setEmail(normalizeEmail(request.email()));
        if (request.phone() != null) customer.setPhone(digitsOnly(request.phone()));
        if (request.cpf() != null) customer.setCpf(blankToNull(request.cpf()));

        customer = customerRepository.save(customer);
        return toResponse(customer, findMainAddress(customer.getId()));
    }

    @Transactional
    public void delete(UUID unitId, UUID customerId) {
        Customer customer = findCustomerOrThrow(customerId, unitId);
        customer.setDeletedAt(OffsetDateTime.now());
        customerRepository.save(customer);
    }

    // --- Address management ---

    @Transactional
    public CustomerAddressResponse addAddress(UUID unitId, UUID customerId, CreateCustomerAddressRequest request) {
        Customer customer = findCustomerOrThrow(customerId, unitId);
        CustomerAddress address = buildAddress(customer, request, false);
        return toAddressResponse(customerAddressRepository.save(address));
    }

    @Transactional(readOnly = true)
    public List<CustomerAddressResponse> listAddresses(UUID unitId, UUID customerId) {
        findCustomerOrThrow(customerId, unitId);
        return customerAddressRepository.findAllByCustomerId(customerId)
                .stream()
                .map(this::toAddressResponse)
                .toList();
    }

    @Transactional
    public CustomerAddressResponse updateAddress(UUID unitId, UUID customerId, UUID addressId,
                                                  UpdateCustomerAddressRequest request) {
        findCustomerOrThrow(customerId, unitId);
        CustomerAddress address = customerAddressRepository.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new EntityNotFoundException("Address not found"));

        if (request.cep() != null) address.setCep(digitsOnly(request.cep()));
        if (request.street() != null) address.setStreet(request.street());
        if (request.number() != null) address.setNumber(request.number());
        if (request.complement() != null) address.setComplement(request.complement());
        if (request.neighborhood() != null) address.setNeighborhood(request.neighborhood());
        if (request.city() != null) address.setCity(request.city());
        if (request.state() != null) address.setState(request.state());

        return toAddressResponse(customerAddressRepository.save(address));
    }

    @Transactional
    public void deleteAddress(UUID unitId, UUID customerId, UUID addressId) {
        findCustomerOrThrow(customerId, unitId);
        CustomerAddress address = customerAddressRepository.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new EntityNotFoundException("Address not found"));
        customerAddressRepository.delete(address);
    }

    // --- Private helpers ---

    private Tenant findTenantOrThrow(UUID tenantId) {
        return tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
    }

    private Unit findUnitOrThrow(UUID unitId, UUID tenantId) {
        return unitRepository.findByIdAndTenantId(unitId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Unit not found"));
    }

    private Customer findCustomerOrThrow(UUID customerId, UUID unitId) {
        return customerRepository.findByIdAndUnitId(customerId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
    }

    private CustomerAddress findMainAddress(UUID customerId) {
        return customerAddressRepository.findByCustomerIdAndMainTrue(customerId).orElse(null);
    }

    private void updateMainAddress(Customer customer, CreateCustomerAddressRequest request) {
        CustomerAddress address = findMainAddress(customer.getId());
        if (address != null) {
            address.setCep(digitsOnly(request.cep()));
            address.setStreet(request.street());
            address.setNumber(request.number());
            address.setComplement(request.complement());
            address.setNeighborhood(request.neighborhood());
            address.setCity(request.city());
            address.setState(request.state());
            customerAddressRepository.save(address);
        } else {
            customerAddressRepository.save(buildAddress(customer, request, true));
        }
    }

    private CustomerAddress buildAddress(Customer customer, CreateCustomerAddressRequest request, boolean main) {
        return CustomerAddress.builder()
                .customer(customer)
                .cep(digitsOnly(request.cep()))
                .street(request.street())
                .number(request.number())
                .complement(request.complement())
                .neighborhood(request.neighborhood())
                .city(request.city())
                .state(request.state())
                .main(main)
                .build();
    }

    private CustomerResponse toResponse(Customer customer, CustomerAddress mainAddress) {
        return new CustomerResponse(
                customer.getId(),
                customer.getName(),
                customer.getEmail(),
                customer.getPhone(),
                customer.getCpf(),
                mainAddress != null ? toAddressResponse(mainAddress) : null,
                customer.getCreatedAt()
        );
    }

    private CustomerAddressResponse toAddressResponse(CustomerAddress address) {
        return new CustomerAddressResponse(
                address.getId(),
                address.getCep(),
                address.getStreet(),
                address.getNumber(),
                address.getComplement(),
                address.getNeighborhood(),
                address.getCity(),
                address.getState(),
                address.isMain(),
                address.getCreatedAt()
        );
    }
}
