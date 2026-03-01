package br.com.starprotecaoai.starprotecaoapi.customer.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByIdAndTenantId(UUID id, UUID tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND lower(c.email) = lower(:email)")
    Optional<Customer> findByEmailAndTenantId(String email, UUID tenantId);

    Optional<Customer> findByCpfAndTenantId(String cpf, UUID tenantId);

    Page<Customer> findAllByTenantId(UUID tenantId, Pageable pageable);

    @Query("""
            SELECT c FROM Customer c
            WHERE c.tenant.id = :tenantId
            AND (lower(c.name) LIKE lower(concat('%', :search, '%'))
                 OR lower(c.email) LIKE lower(concat('%', :search, '%'))
                 OR c.phone LIKE concat('%', :search, '%')
                 OR c.cpf LIKE concat('%', :search, '%'))
            """)
    Page<Customer> searchByTenantId(UUID tenantId, String search, Pageable pageable);
}
