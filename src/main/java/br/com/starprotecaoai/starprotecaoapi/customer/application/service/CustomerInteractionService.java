package br.com.starprotecaoai.starprotecaoapi.customer.application.service;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerInteractionRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerInteractionResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.CustomerInteraction;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerInteractionRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

@Service
@RequiredArgsConstructor
public class CustomerInteractionService {

    private final CustomerInteractionRepository interactionRepository;
    private final CustomerRepository customerRepository;

    @Transactional
    public CustomerInteractionResponse create(UUID unitId, UUID customerId, UUID authorId,
                                               CreateCustomerInteractionRequest request) {
        Customer customer = findCustomerOrThrow(customerId, unitId);

        CustomerInteraction interaction = CustomerInteraction.builder()
                .customer(customer)
                .tenantId(customer.getTenant().getId())
                .authorId(authorId)
                .type(request.type())
                .result(request.result())
                .description(request.description())
                .scheduledFollowUp(request.scheduledFollowUp())
                .build();
        interaction = interactionRepository.save(interaction);

        return toResponse(interaction);
    }

    @Transactional(readOnly = true)
    public Page<CustomerInteractionResponse> list(UUID unitId, UUID customerId, Pageable pageable) {
        Customer customer = findCustomerOrThrow(customerId, unitId);
        return interactionRepository.findAllByCustomerIdAndTenantId(customerId, customer.getTenant().getId(), pageable)
                .map(this::toResponse);
    }

    private Customer findCustomerOrThrow(UUID customerId, UUID unitId) {
        return customerRepository.findByIdAndUnitId(customerId, unitId)
                .orElseThrow(() -> new EntityNotFoundException("Customer not found"));
    }

    private CustomerInteractionResponse toResponse(CustomerInteraction interaction) {
        return new CustomerInteractionResponse(
                interaction.getId(),
                interaction.getCustomer().getId(),
                interaction.getAuthorId(),
                interaction.getType(),
                interaction.getResult(),
                interaction.getDescription(),
                interaction.getScheduledFollowUp(),
                interaction.getCreatedAt()
        );
    }
}
