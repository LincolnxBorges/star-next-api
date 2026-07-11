package br.com.starprotecaoai.starprotecaoapi.financial.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface FinancialEntryRepository extends JpaRepository<FinancialEntry, UUID>, JpaSpecificationExecutor<FinancialEntry> {

    Optional<FinancialEntry> findByIdAndUnitId(UUID id, UUID unitId);

    // Carrega o contract junto na query da página (ToOne) — evita o N+1 de e.getContract() no toResponse da listagem.
    @Override
    @EntityGraph(attributePaths = "contract")
    Page<FinancialEntry> findAll(Specification<FinancialEntry> spec, Pageable pageable);

    // Agregação para o summary/KPIs: uma linha [status, direction, sum(amount), count] por combinação.
    // Janela de vencimento meio-aberta [start, end) como nas agregações de período do dashboard.
    @Query("""
            select fe.status, fe.direction, coalesce(sum(fe.amount), 0), count(fe)
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.dueDate >= :start and fe.dueDate < :end
            group by fe.status, fe.direction
            """)
    List<Object[]> aggregateByUnit(@Param("unitId") UUID unitId,
                                   @Param("start") OffsetDateTime start,
                                   @Param("end") OffsetDateTime end);

    // Escopo SELLER: FinancialEntry não tem seller direto — restringe via contract.seller (igual ao ownedBySellerViaContract).
    @Query("""
            select fe.status, fe.direction, coalesce(sum(fe.amount), 0), count(fe)
            from FinancialEntry fe
            where fe.unit.id = :unitId and fe.contract.seller.id = :sellerId
              and fe.dueDate >= :start and fe.dueDate < :end
            group by fe.status, fe.direction
            """)
    List<Object[]> aggregateByUnitAndSeller(@Param("unitId") UUID unitId,
                                            @Param("sellerId") UUID sellerId,
                                            @Param("start") OffsetDateTime start,
                                            @Param("end") OffsetDateTime end);

    // Job diário: marca em lote os PENDENTE já vencidos. Não passa por evento/auditoria por lançamento (estado mecânico).
    // Bulk JPQL não dispara @UpdateTimestamp nem o optimistic locking (@Version), então updatedAt e version são bumpados à mão.
    @Modifying(clearAutomatically = true)
    @Query("""
            update FinancialEntry fe
               set fe.status = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus.VENCIDO,
                   fe.updatedAt = :now,
                   fe.version = fe.version + 1
             where fe.status = br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus.PENDENTE
               and fe.dueDate < :now
            """)
    int markOverdue(@Param("now") OffsetDateTime now);
}
