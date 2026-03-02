package br.com.starprotecaoai.starprotecaoapi.contract.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface ContractRepository extends JpaRepository<Contract, UUID>, JpaSpecificationExecutor<Contract> {

    Page<Contract> findAllByUnitId(UUID unitId, Pageable pageable);

    Page<Contract> findAllByUnitIdAndStatus(UUID unitId, ContractStatus status, Pageable pageable);

    Page<Contract> findAllByUnitIdAndCustomerId(UUID unitId, UUID customerId, Pageable pageable);

    Optional<Contract> findByIdAndUnitId(UUID id, UUID unitId);

    boolean existsByQuotationId(UUID quotationId);

    long countByTenantIdAndStatus(UUID tenantId, ContractStatus status);

    long countByUnitIdAndStatus(UUID unitId, ContractStatus status);

    @Query("SELECT COALESCE(MAX(CAST(SUBSTRING(c.contractNumber, 6) AS integer)), 0) " +
           "FROM Contract c WHERE c.tenant.id = :tenantId AND c.contractNumber LIKE :yearPrefix")
    int findMaxSequenceForTenantAndYear(@Param("tenantId") UUID tenantId, @Param("yearPrefix") String yearPrefix);
}
