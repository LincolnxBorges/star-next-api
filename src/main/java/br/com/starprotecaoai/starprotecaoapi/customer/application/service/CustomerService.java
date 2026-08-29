package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.CustomerAddress;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.enums.ConsentSource;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerAddressRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.dao.DataIntegrityViolationException;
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
        String cpf = digitsOnly(blankToNull(request.cpf()));

        // POST /customers cria um NOVO associado. Se já existir um no tenant (por e-mail ou CPF),
        // rejeita com 409 em vez de sobrescrever silenciosamente (a semântica find-or-create fica
        // restrita a findOrCreateByEmail, usada pela cotação). Dedup por TENANT casa com os índices
        // únicos idx_customers_tenant_email/cpf — evita o 409 do banco em tenants multi-unidade.
        if (customerRepository.findByEmailAndTenantId(email, tenantId).isPresent()
                || (cpf != null && customerRepository.findByCpfAndTenantId(cpf, tenantId).isPresent())) {
            throw new DataIntegrityViolationException(
                    "Já existe um associado com este e-mail ou CPF nesta operadora");
        }

        // Cadastro criado pelo painel: se veio marcado, o consentimento foi colhido pela operadora
        // fora do sistema, e é ela quem declara isso.
        return insertNewCustomer(tenant, unit, email, cpf, request, ConsentSource.ADMIN);
    }

    /** Cria um novo Customer com endereço principal. Compartilhado por {@link #create} e {@link #findOrCreateByEmail}. */
    private CustomerResponse insertNewCustomer(Tenant tenant, Unit unit, String email, String cpf,
                                               CreateCustomerRequest request,
                                               ConsentSource whatsappConsentSource) {
        Customer customer = Customer.builder()
                .tenant(tenant)
                .unit(unit)
                .name(request.name().trim())
                .email(email)
                .phone(digitsOnly(request.phone()))
                .cpf(cpf)
                .build();
        // Boolean.TRUE.equals: o campo é nulável de propósito — WhatsApp Flows e painel montam este
        // DTO sem checkbox nenhum, e "não perguntei" não pode virar consentimento.
        if (Boolean.TRUE.equals(request.whatsappOptIn())) {
            customer.grantWhatsappConsent(whatsappConsentSource);
        }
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
    public CustomerResponse findOrCreateByEmail(UUID tenantId, UUID unitId, CreateCustomerRequest request,
                                                ConsentSource whatsappConsentSource) {
        Tenant tenant = findTenantOrThrow(tenantId);
        Unit unit = findUnitOrThrow(unitId, tenantId);

        String email = normalizeEmail(request.email());
        String cpf = digitsOnly(blankToNull(request.cpf()));

        // Dedup por TENANT: um associado existente em qualquer unidade da operadora é reutilizado,
        // desbloqueando a criação de cotação numa outra unidade (antes quebrava com 409 do banco).
        Optional<Customer> existing = customerRepository.findByEmailAndTenantId(email, tenantId);
        if (existing.isEmpty() && cpf != null) {
            existing = customerRepository.findByCpfAndTenantId(cpf, tenantId);
        }
        if (existing.isPresent()) {
            // ⚠️ O opt-in de WhatsApp do payload é IGNORADO aqui, e é a extensão natural da regra
            // não-destrutiva acima. Este caminho atende o funil ANÔNIMO: quem digitasse o e-mail de um
            // associado existente ligaria o WhatsApp dele — e as mensagens iriam para o telefone que já
            // estava no cadastro, não para o do visitante. Seria dar a um estranho o poder de fazer a
            // operadora mandar WhatsApp para um associado. Ligar o canal de quem já existe é operação
            // do painel (PUT /customers/{id}), com usuário autenticado assumindo a declaração.
            Customer customer = existing.get();
            return toResponse(customer, findMainAddress(customer.getId()));
        }

        return insertNewCustomer(tenant, unit, email, cpf, request, whatsappConsentSource);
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
                // merge (a,b)->a: defensivo contra >1 endereço main por cliente (dado legado),
                // que sem função de merge estouraria IllegalStateException e derrubaria a listagem toda
                .collect(Collectors.toMap(a -> a.getCustomer().getId(), Function.identity(), (a, b) -> a));

        return customers.map(c -> toResponse(c, mainAddresses.get(c.getId())));
    }

    @Transactional
    public CustomerResponse update(UUID unitId, UUID customerId, UpdateCustomerRequest request) {
        Customer customer = findCustomerOrThrow(customerId, unitId);

        if (request.name() != null) customer.setName(request.name().trim());
        if (request.email() != null) customer.setEmail(normalizeEmail(request.email()));
        if (request.phone() != null) customer.setPhone(digitsOnly(request.phone()));
        if (request.cpf() != null) customer.setCpf(digitsOnly(blankToNull(request.cpf())));
        applyNotificationPreferences(customer, request);

        customer = customerRepository.save(customer);
        return toResponse(customer, findMainAddress(customer.getId()));
    }

    /**
     * Preferências de notificação vindas do painel (V55).
     *
     * <p>O e-mail é um setter simples — é opt-out, e desligar não exige prova. O WhatsApp passa pelos
     * métodos de consentimento da entidade porque lá os três campos (flag, data e origem) mudam
     * juntos: ligar sem carimbar a origem produziria exatamente o "sim" que a operadora não consegue
     * demonstrar de onde veio.
     *
     * <p>Religar já ligado <b>renova a data</b> — é o comportamento certo: quem reafirma o
     * consentimento hoje consentiu hoje, e é essa data que a Meta pergunta.
     */
    private static void applyNotificationPreferences(Customer customer, UpdateCustomerRequest request) {
        if (request.notifyEmail() != null) {
            customer.setNotifyEmail(request.notifyEmail());
            customer.setEmailOptOutAt(request.notifyEmail() ? null : OffsetDateTime.now());
        }
        if (request.notifyWhatsapp() != null) {
            if (request.notifyWhatsapp()) {
                customer.grantWhatsappConsent(ConsentSource.ADMIN);
            } else {
                customer.revokeWhatsappConsent();
            }
        }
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
        return customerAddressRepository.findFirstByCustomerIdAndMainTrueOrderByCreatedAtDesc(customerId).orElse(null);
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
                customer.isNotifyEmail(),
                customer.isNotifyWhatsapp(),
                customer.getWhatsappOptInAt(),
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
