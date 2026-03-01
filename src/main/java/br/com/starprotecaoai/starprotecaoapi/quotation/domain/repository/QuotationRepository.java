package br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface QuotationRepository extends JpaRepository<Quotation, UUID> {

    Page<Quotation> findAllByUnitId(UUID unitId, Pageable pageable);

    Page<Quotation> findAllByUnitIdAndStatus(UUID unitId, QuotationStatus status, Pageable pageable);

    Page<Quotation> findAllByUnitIdAndSellerId(UUID unitId, UUID sellerId, Pageable pageable);

    Optional<Quotation> findByIdAndUnitId(UUID id, UUID unitId);

    long countByUnitIdAndSellerIdAndStatus(UUID unitId, UUID sellerId, QuotationStatus status);
}
