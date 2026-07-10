package br.com.starprotecaoai.starprotecaoapi.customer.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.Optional;
import java.util.UUID;

public interface CustomerRepository extends JpaRepository<Customer, UUID> {

    Optional<Customer> findByIdAndUnitId(UUID id, UUID unitId);

    @Query("SELECT c FROM Customer c WHERE c.unit.id = :unitId AND lower(c.email) = lower(:email)")
    Optional<Customer> findByEmailAndUnitId(String email, UUID unitId);

    Optional<Customer> findByCpfAndUnitId(String cpf, UUID unitId);

    // Dedup por TENANT — casa com os índices únicos idx_customers_tenant_email/cpf (V12);
    // exclui soft-deleted (deleted_at), como os próprios índices parciais.
    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND lower(c.email) = lower(:email) AND c.deletedAt IS NULL")
    Optional<Customer> findByEmailAndTenantId(String email, UUID tenantId);

    @Query("SELECT c FROM Customer c WHERE c.tenant.id = :tenantId AND c.cpf = :cpf AND c.deletedAt IS NULL")
    Optional<Customer> findByCpfAndTenantId(String cpf, UUID tenantId);

    @Query("SELECT c FROM Customer c WHERE c.id = :id AND c.tenant.id = :tenantId AND c.deletedAt IS NULL")
    Optional<Customer> findByIdAndTenantId(UUID id, UUID tenantId);

    Page<Customer> findAllByUnitId(UUID unitId, Pageable pageable);

    @Query("""
            SELECT c FROM Customer c
            WHERE c.unit.id = :unitId
            AND (lower(c.name) LIKE lower(concat('%', :search, '%'))
                 OR lower(c.email) LIKE lower(concat('%', :search, '%'))
                 OR c.phone LIKE concat('%', :search, '%')
                 OR c.cpf LIKE concat('%', :search, '%'))
            """)
    Page<Customer> searchByUnitId(UUID unitId, String search, Pageable pageable);

    long countByTenantId(UUID tenantId);

    long countByUnitId(UUID unitId);
}
