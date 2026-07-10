package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SinistroRepository extends JpaRepository<Sinistro, UUID>, JpaSpecificationExecutor<Sinistro> {

    Optional<Sinistro> findByIdAndUnitId(UUID id, UUID unitId);

    // Carrega as associações ToOne junto na query da página — evita o N+1 de contract/customer/vehicle no toResponse.
    @Override
    @EntityGraph(attributePaths = {"contract", "customer", "vehicle"})
    Page<Sinistro> findAll(Specification<Sinistro> spec, Pageable pageable);

    long countByTenantIdAndStatus(UUID tenantId, SinistroStatus status);

    long countByUnitIdAndStatus(UUID unitId, SinistroStatus status);

    @Query("select count(s) from Sinistro s where s.contract.seller.id = :sellerId and s.status = :status")
    long countBySellerViaContractAndStatus(@Param("sellerId") UUID sellerId, @Param("status") SinistroStatus status);

    // --- Agregações do dashboard (GROUP BY status) — retornam [status, count]; o service preenche zeros. ---

    @Query("select s.status, count(s) from Sinistro s where s.tenant.id = :tenantId group by s.status")
    List<Object[]> countGroupedByStatusForTenant(@Param("tenantId") UUID tenantId);

    @Query("select s.status, count(s) from Sinistro s where s.unit.id = :unitId group by s.status")
    List<Object[]> countGroupedByStatusForUnit(@Param("unitId") UUID unitId);

    @Query("select s.status, count(s) from Sinistro s where s.contract.seller.id = :sellerId group by s.status")
    List<Object[]> countGroupedByStatusForSellerViaContract(@Param("sellerId") UUID sellerId);
}
