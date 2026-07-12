package br.com.starprotecaoai.starprotecaoapi.contract.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.math.BigDecimal;
import java.util.Optional;
import java.util.UUID;

public interface ContractRepository extends JpaRepository<Contract, UUID>, JpaSpecificationExecutor<Contract> {

    Optional<Contract> findByIdAndUnitId(UUID id, UUID unitId);

    // Resolução por nº de contrato (YYYY-NNNN) para a tool navegar — escopado por unidade.
    Optional<Contract> findByContractNumberAndUnitId(String contractNumber, UUID unitId);

    boolean existsByQuotationId(UUID quotationId);

    long countByTenantIdAndStatus(UUID tenantId, ContractStatus status);

    long countByUnitIdAndStatus(UUID unitId, ContractStatus status);

    long countBySellerIdAndStatus(UUID sellerId, ContractStatus status);

    // Receita mensal contratada da unidade = soma das mensalidades dos contratos ATIVOS (denominador da
    // sinistralidade na v1; recorrência de mensalidade ainda não existe, então usa-se a receita contratada).
    @Query("""
            select coalesce(sum(c.quotation.monthlyFee), 0) from Contract c
            where c.unit.id = :unitId
              and c.status = br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus.ACTIVE
            """)
    BigDecimal sumContractedMonthlyRevenueForUnit(@Param("unitId") UUID unitId);
}
