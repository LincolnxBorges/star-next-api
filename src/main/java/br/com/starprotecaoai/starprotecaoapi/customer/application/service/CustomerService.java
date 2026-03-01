package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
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
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CustomerService {

    private final CustomerRepository customerRepository;
    private final CustomerAddressRepository customerAddressRepository;
    private final TenantRepository tenantRepository;

    @Transactional
    public CustomerResponse create(UUID tenantId, CreateCustomerRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));

        String normalizedEmail = request.email().trim().toLowerCase();
        String strippedPhone = request.phone().replaceAll("\\D", "");

        if (request.cpf() != null && !request.cpf().isBlank()) {
            validateCpf(request.cpf());
        }

        Customer customer = Customer.builder()
                .tenant(tenant)
                .name(request.name().trim())
                .email(normalizedEmail)
                .phone(strippedPhone)
                .cpf(request.cpf() != null && !request.cpf().isBlank() ? request.cpf().trim() : null)
                .build();
        customer = customerRepository.save(customer);

        CustomerAddress address = CustomerAddress.builder()
                .customer(customer)
                .cep(request.cep().replaceAll("\\D", ""))
                .street(request.street())
                .number(request.number())
                .complement(request.complement())
                .neighborhood(request.neighborhood())
                .city(request.city())
                .state(request.state())
                .main(true)
                .build();
        address = customerAddressRepository.save(address);

        return toResponse(customer, address);
    }

    @Transactional
    public CustomerResponse findOrCreateByEmail(UUID tenantId, CreateCustomerRequest request) {
        String normalizedEmail = request.email().trim().toLowerCase();

        return customerRepository.findByEmailAndTenantId(normalizedEmail, tenantId)
                .map(existing -> {
                    existing.setName(request.name().trim());
                    existing.setPhone(request.phone().replaceAll("\\D", ""));
                    if (request.cpf() != null && !request.cpf().isBlank()) {
                        validateCpf(request.cpf());
                        existing.setCpf(request.cpf().trim());
                    }
                    existing = customerRepository.save(existing);
                    CustomerAddress mainAddress = findMainAddress(existing.getId());
                    return toResponse(existing, mainAddress);
                })
                .orElseGet(() -> create(tenantId, request));
    }

    @Transactional(readOnly = true)
    public CustomerResponse getById(UUID tenantId, UUID customerId) {
        Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
        CustomerAddress mainAddress = findMainAddress(customer.getId());
        return toResponse(customer, mainAddress);
    }

    @Transactional(readOnly = true)
    public Page<CustomerResponse> list(UUID tenantId, String search, Pageable pageable) {
        Page<Customer> customers;
        if (search != null && !search.isBlank()) {
            customers = customerRepository.searchByTenantId(tenantId, search.trim(), pageable);
        } else {
            customers = customerRepository.findAllByTenantId(tenantId, pageable);
        }
        return customers.map(c -> toResponse(c, findMainAddress(c.getId())));
    }

    @Transactional
    public CustomerResponse update(UUID tenantId, UUID customerId, UpdateCustomerRequest request) {
        Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));

        if (request.name() != null) customer.setName(request.name().trim());
        if (request.email() != null) customer.setEmail(request.email().trim().toLowerCase());
        if (request.phone() != null) customer.setPhone(request.phone().replaceAll("\\D", ""));
        if (request.cpf() != null) {
            if (request.cpf().isBlank()) {
                customer.setCpf(null);
            } else {
                validateCpf(request.cpf());
                customer.setCpf(request.cpf().trim());
            }
        }

        customer = customerRepository.save(customer);
        CustomerAddress mainAddress = findMainAddress(customer.getId());
        return toResponse(customer, mainAddress);
    }

    @Transactional
    public void delete(UUID tenantId, UUID customerId) {
        Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
        customer.setDeletedAt(OffsetDateTime.now());
        customerRepository.save(customer);
    }

    // --- Address management ---

    @Transactional
    public CustomerAddressResponse addAddress(UUID tenantId, UUID customerId, CreateCustomerAddressRequest request) {
        Customer customer = customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));

        CustomerAddress address = CustomerAddress.builder()
                .customer(customer)
                .cep(request.cep().replaceAll("\\D", ""))
                .street(request.street())
                .number(request.number())
                .complement(request.complement())
                .neighborhood(request.neighborhood())
                .city(request.city())
                .state(request.state())
                .main(false)
                .build();
        address = customerAddressRepository.save(address);

        return toAddressResponse(address);
    }

    @Transactional(readOnly = true)
    public List<CustomerAddressResponse> listAddresses(UUID tenantId, UUID customerId) {
        customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
        return customerAddressRepository.findAllByCustomerId(customerId)
                .stream()
                .map(this::toAddressResponse)
                .toList();
    }

    @Transactional
    public CustomerAddressResponse updateAddress(UUID tenantId, UUID customerId, UUID addressId,
                                                  UpdateCustomerAddressRequest request) {
        customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
        CustomerAddress address = customerAddressRepository.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new EntityNotFoundException("Address not found"));

        if (request.cep() != null) address.setCep(request.cep().replaceAll("\\D", ""));
        if (request.street() != null) address.setStreet(request.street());
        if (request.number() != null) address.setNumber(request.number());
        if (request.complement() != null) address.setComplement(request.complement());
        if (request.neighborhood() != null) address.setNeighborhood(request.neighborhood());
        if (request.city() != null) address.setCity(request.city());
        if (request.state() != null) address.setState(request.state());

        address = customerAddressRepository.save(address);
        return toAddressResponse(address);
    }

    @Transactional
    public void deleteAddress(UUID tenantId, UUID customerId, UUID addressId) {
        customerRepository.findByIdAndTenantId(customerId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
        CustomerAddress address = customerAddressRepository.findByIdAndCustomerId(addressId, customerId)
                .orElseThrow(() -> new EntityNotFoundException("Address not found"));
        customerAddressRepository.delete(address);
    }

    // --- Private helpers ---

    private CustomerAddress findMainAddress(UUID customerId) {
        return customerAddressRepository.findAllByCustomerId(customerId)
                .stream()
                .filter(CustomerAddress::isMain)
                .findFirst()
                .orElse(null);
    }

    private void validateCpf(String cpf) {
        String digits = cpf.replaceAll("\\D", "");
        if (digits.length() != 11) {
            throw new IllegalArgumentException("CPF must have 11 digits");
        }
        if (digits.chars().distinct().count() == 1) {
            throw new IllegalArgumentException("Invalid CPF");
        }

        int sum = 0;
        for (int i = 0; i < 9; i++) {
            sum += (digits.charAt(i) - '0') * (10 - i);
        }
        int firstCheck = 11 - (sum % 11);
        if (firstCheck >= 10) firstCheck = 0;
        if (firstCheck != (digits.charAt(9) - '0')) {
            throw new IllegalArgumentException("Invalid CPF");
        }

        sum = 0;
        for (int i = 0; i < 10; i++) {
            sum += (digits.charAt(i) - '0') * (11 - i);
        }
        int secondCheck = 11 - (sum % 11);
        if (secondCheck >= 10) secondCheck = 0;
        if (secondCheck != (digits.charAt(10) - '0')) {
            throw new IllegalArgumentException("Invalid CPF");
        }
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
