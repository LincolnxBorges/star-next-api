package br.com.starprotecaoai.starprotecaoapi.seller.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface SellerRepository extends JpaRepository<Seller, UUID> {

    Optional<Seller> findByIdAndTenantId(UUID id, UUID tenantId);

    Optional<Seller> findByUserIdAndTenantId(UUID userId, UUID tenantId);

    Page<Seller> findAllByTenantId(UUID tenantId, Pageable pageable);

    Page<Seller> findAllByTenantIdAndStatus(UUID tenantId, SellerStatus status, Pageable pageable);

    @Query("""
            SELECT s FROM Seller s JOIN s.user u
            WHERE s.tenant.id = :tenantId
            AND (lower(u.fullName) LIKE lower(concat('%', :search, '%'))
                 OR lower(u.email) LIKE lower(concat('%', :search, '%'))
                 OR u.phone LIKE concat('%', :search, '%'))
            """)
    Page<Seller> searchByTenantId(UUID tenantId, String search, Pageable pageable);

    @Query("""
            SELECT s FROM Seller s JOIN s.user u
            WHERE s.tenant.id = :tenantId AND s.status = :status
            AND (lower(u.fullName) LIKE lower(concat('%', :search, '%'))
                 OR lower(u.email) LIKE lower(concat('%', :search, '%'))
                 OR u.phone LIKE concat('%', :search, '%'))
            """)
    Page<Seller> searchByTenantIdAndStatus(UUID tenantId, SellerStatus status, String search, Pageable pageable);

    List<Seller> findAllByTenantIdAndStatus(UUID tenantId, SellerStatus status);

    @Query("""
            SELECT s FROM Seller s
            JOIN SellerUnitAssignment sua ON sua.seller = s
            WHERE s.tenant.id = :tenantId
              AND sua.unit.id = :unitId
              AND s.status = :status
            """)
    List<Seller> findAllByTenantIdAndUnitIdAndStatus(UUID tenantId, UUID unitId, SellerStatus status);

    // Variantes com JOIN FETCH do user, usadas pelo dashboard para evitar o N+1 de seller.getUser().

    @Query("SELECT s FROM Seller s JOIN FETCH s.user WHERE s.tenant.id = :tenantId AND s.status = :status")
    List<Seller> findAllWithUserByTenantIdAndStatus(UUID tenantId, SellerStatus status);

    @Query("""
            SELECT s FROM Seller s JOIN FETCH s.user
            JOIN SellerUnitAssignment sua ON sua.seller = s
            WHERE s.tenant.id = :tenantId
              AND sua.unit.id = :unitId
              AND s.status = :status
            """)
    List<Seller> findAllWithUserByTenantIdAndUnitIdAndStatus(UUID tenantId, UUID unitId, SellerStatus status);
}
