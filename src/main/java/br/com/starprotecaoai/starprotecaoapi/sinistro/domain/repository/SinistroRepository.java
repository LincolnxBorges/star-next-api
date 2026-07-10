package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.Optional;
import java.util.UUID;

public interface SinistroRepository extends JpaRepository<Sinistro, UUID>, JpaSpecificationExecutor<Sinistro> {

    Optional<Sinistro> findByIdAndUnitId(UUID id, UUID unitId);

    long countByTenantIdAndStatus(UUID tenantId, SinistroStatus status);

    long countByUnitIdAndStatus(UUID unitId, SinistroStatus status);

    @Query("select count(s) from Sinistro s where s.contract.seller.id = :sellerId and s.status = :status")
    long countBySellerViaContractAndStatus(@Param("sellerId") UUID sellerId, @Param("status") SinistroStatus status);
}
