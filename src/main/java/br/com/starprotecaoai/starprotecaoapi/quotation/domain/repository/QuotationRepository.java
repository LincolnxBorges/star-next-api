package br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.JpaSpecificationExecutor;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface QuotationRepository extends JpaRepository<Quotation, UUID>, JpaSpecificationExecutor<Quotation> {

    Page<Quotation> findAllByUnitId(UUID unitId, Pageable pageable);

    Page<Quotation> findAllByUnitIdAndStatus(UUID unitId, QuotationStatus status, Pageable pageable);

    Page<Quotation> findAllByUnitIdAndSellerId(UUID unitId, UUID sellerId, Pageable pageable);

    Optional<Quotation> findByIdAndUnitId(UUID id, UUID unitId);

    long countByUnitIdAndSellerIdAndStatus(UUID unitId, UUID sellerId, QuotationStatus status);

    long countByUnitIdAndStatus(UUID unitId, QuotationStatus status);

    long countByTenantIdAndStatus(UUID tenantId, QuotationStatus status);

    long countByTenantIdAndStatusAndCreatedAtBetween(UUID tenantId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

    long countByUnitIdAndStatusAndCreatedAtBetween(UUID unitId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

    long countByTenantIdAndSellerIdAndStatusAndCreatedAtBetween(UUID tenantId, UUID sellerId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

    long countByUnitIdAndSellerIdAndStatusAndCreatedAtBetween(UUID unitId, UUID sellerId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

    long countBySellerIdAndStatus(UUID sellerId, QuotationStatus status);

    long countBySellerIdAndStatusAndCreatedAtBetween(UUID sellerId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

    @Query("select count(distinct q.customer.id) from Quotation q where q.seller.id = :sellerId")
    long countDistinctCustomersBySellerId(@Param("sellerId") UUID sellerId);

    // --- Agregações do dashboard (GROUP BY, janela meio-aberta [start, end)) ---
    // Retornam linhas [status, count] ou [sellerId, status, count]; o service preenche zeros
    // para os status ausentes. Substituem os loops de count por status/vendedor (N+1 do dashboard).

    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationStatusCount(
                q.status, count(q))
            from Quotation q
            where q.tenant.id = :tenantId and q.createdAt >= :start and q.createdAt < :end
            group by q.status
            """)
    List<QuotationStatusCount> countGroupedByStatusForTenantInPeriod(@Param("tenantId") UUID tenantId,
                                                                     @Param("start") OffsetDateTime start,
                                                                     @Param("end") OffsetDateTime end);

    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationStatusCount(
                q.status, count(q))
            from Quotation q
            where q.unit.id = :unitId and q.createdAt >= :start and q.createdAt < :end
            group by q.status
            """)
    List<QuotationStatusCount> countGroupedByStatusForUnitInPeriod(@Param("unitId") UUID unitId,
                                                                   @Param("start") OffsetDateTime start,
                                                                   @Param("end") OffsetDateTime end);

    @Query("""
            select new br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationStatusCount(
                q.status, count(q))
            from Quotation q
            where q.seller.id = :sellerId and q.createdAt >= :start and q.createdAt < :end
            group by q.status
            """)
    List<QuotationStatusCount> countGroupedByStatusForSellerInPeriod(@Param("sellerId") UUID sellerId,
                                                                     @Param("start") OffsetDateTime start,
                                                                     @Param("end") OffsetDateTime end);

    @Query("""
            select q.seller.id, q.status, count(q) from Quotation q
            where q.tenant.id = :tenantId and q.createdAt >= :start and q.createdAt < :end
            group by q.seller.id, q.status
            """)
    List<Object[]> countGroupedBySellerAndStatusForTenantInPeriod(@Param("tenantId") UUID tenantId,
                                                                   @Param("start") OffsetDateTime start,
                                                                   @Param("end") OffsetDateTime end);

    @Query("""
            select q.seller.id, q.status, count(q) from Quotation q
            where q.unit.id = :unitId and q.createdAt >= :start and q.createdAt < :end
            group by q.seller.id, q.status
            """)
    List<Object[]> countGroupedBySellerAndStatusForUnitInPeriod(@Param("unitId") UUID unitId,
                                                                 @Param("start") OffsetDateTime start,
                                                                 @Param("end") OffsetDateTime end);

    // --- Oportunidades (tool de IA): APPROVED paradas (prontas p/ converter) + PENDING a expirar, por urgência.
    // Índice parcial idx_quotations_expiring (V47) cobre unit_id + expires_at nos status quentes.

    @Query("""
            select q from Quotation q
            where q.unit.id = :unitId
              and q.expiresAt >= :now
              and (q.status = br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus.APPROVED
                   or (q.status = br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus.PENDING
                       and q.expiresAt < :expiringBefore))
            order by q.expiresAt asc
            """)
    List<Quotation> findOpportunitiesForUnit(@Param("unitId") UUID unitId,
                                             @Param("now") OffsetDateTime now,
                                             @Param("expiringBefore") OffsetDateTime expiringBefore,
                                             Pageable pageable);

    @Query("""
            select q from Quotation q
            where q.seller.id = :sellerId
              and q.unit.id = :unitId
              and q.expiresAt >= :now
              and (q.status = br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus.APPROVED
                   or (q.status = br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus.PENDING
                       and q.expiresAt < :expiringBefore))
            order by q.expiresAt asc
            """)
    List<Quotation> findOpportunitiesForSeller(@Param("sellerId") UUID sellerId,
                                               @Param("unitId") UUID unitId,
                                               @Param("now") OffsetDateTime now,
                                               @Param("expiringBefore") OffsetDateTime expiringBefore,
                                               Pageable pageable);
}
