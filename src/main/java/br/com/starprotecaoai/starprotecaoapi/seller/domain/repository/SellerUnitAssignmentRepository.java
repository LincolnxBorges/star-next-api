package br.com.starprotecaoai.starprotecaoapi.seller.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerUnitAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SellerUnitAssignmentRepository extends JpaRepository<SellerUnitAssignment, UUID> {

    List<SellerUnitAssignment> findAllByUnitId(UUID unitId);

    List<SellerUnitAssignment> findAllBySellerId(UUID sellerId);

    boolean existsBySellerIdAndUnitId(UUID sellerId, UUID unitId);

    Optional<SellerUnitAssignment> findBySellerIdAndUnitId(UUID sellerId, UUID unitId);

    void deleteAllBySellerId(UUID sellerId);

    @Query("SELECT COALESCE(MAX(sua.roundRobinPosition), 0) FROM SellerUnitAssignment sua WHERE sua.unit.id = :unitId")
    int findMaxRoundRobinPositionByUnitId(UUID unitId);

    @Query("""
            SELECT sua FROM SellerUnitAssignment sua
            JOIN sua.seller s
            WHERE sua.unit.id = :unitId AND s.status = 'ACTIVE' AND sua.roundRobinPosition IS NOT NULL
            ORDER BY s.lastAssignmentAt ASC NULLS FIRST, sua.roundRobinPosition ASC, s.createdAt ASC
            """)
    List<SellerUnitAssignment> findActiveInRoundRobinOrder(UUID unitId);

    @Query("""
            SELECT sua FROM SellerUnitAssignment sua
            JOIN sua.seller s
            WHERE sua.unit.id = :unitId AND s.status = 'ACTIVE' AND sua.roundRobinPosition IS NOT NULL
            ORDER BY sua.roundRobinPosition ASC
            """)
    List<SellerUnitAssignment> findActiveWithPositionOrdered(UUID unitId);
}
