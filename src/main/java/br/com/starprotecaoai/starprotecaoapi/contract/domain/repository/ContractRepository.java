package br.com.starprotecaoai.starprotecaoapi.contract.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;

import java.util.Optional;
import java.util.UUID;

public interface ContractRepository extends JpaRepository<Contract, UUID>, JpaSpecificationExecutor<Contract> {

    Optional<Contract> findByIdAndUnitId(UUID id, UUID unitId);

    boolean existsByQuotationId(UUID quotationId);

    long countByTenantIdAndStatus(UUID tenantId, ContractStatus status);

    long countByUnitIdAndStatus(UUID unitId, ContractStatus status);

    long countBySellerIdAndStatus(UUID sellerId, ContractStatus status);
}
