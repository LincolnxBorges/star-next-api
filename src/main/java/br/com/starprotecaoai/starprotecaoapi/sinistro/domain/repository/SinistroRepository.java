package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SinistroRepository extends JpaRepository<Sinistro, UUID>, JpaSpecificationExecutor<Sinistro> {

    Page<Sinistro> findAllByUnitId(UUID unitId, Pageable pageable);

    Page<Sinistro> findAllByUnitIdAndStatus(UUID unitId, SinistroStatus status, Pageable pageable);

    Page<Sinistro> findAllByUnitIdAndContractId(UUID unitId, UUID contractId, Pageable pageable);

    Page<Sinistro> findAllByUnitIdAndType(UUID unitId, SinistroType type, Pageable pageable);

    Optional<Sinistro> findByIdAndUnitId(UUID id, UUID unitId);

    long countByTenantIdAndStatus(UUID tenantId, SinistroStatus status);

    long countByUnitIdAndStatus(UUID unitId, SinistroStatus status);

    @Query("SELECT COALESCE(MAX(CAST(SUBSTRING(s.claimNumber, 10) AS integer)), 0) " +
           "FROM Sinistro s WHERE s.tenant.id = :tenantId AND s.claimNumber LIKE :yearPrefix")
    int findMaxSequenceForTenantAndYear(@Param("tenantId") UUID tenantId, @Param("yearPrefix") String yearPrefix);
}
