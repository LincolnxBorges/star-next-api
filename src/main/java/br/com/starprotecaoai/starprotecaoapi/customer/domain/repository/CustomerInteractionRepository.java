package br.com.starprotecaoai.starprotecaoapi.customer.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.CustomerInteraction;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.UUID;

public interface CustomerInteractionRepository extends JpaRepository<CustomerInteraction, UUID> {

    Page<CustomerInteraction> findAllByCustomerIdAndTenantId(UUID customerId, UUID tenantId, Pageable pageable);
}
