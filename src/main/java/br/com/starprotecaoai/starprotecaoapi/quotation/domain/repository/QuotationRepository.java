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
}
