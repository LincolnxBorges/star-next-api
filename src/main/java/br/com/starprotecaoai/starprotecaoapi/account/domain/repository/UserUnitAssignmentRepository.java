package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserUnitAssignment;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserUnitAssignmentRepository extends JpaRepository<UserUnitAssignment, UUID> {
    List<UserUnitAssignment> findAllByUserIdAndTenantId(UUID userId, UUID tenantId);
    Optional<UserUnitAssignment> findByUserIdAndUnitId(UUID userId, UUID unitId);
    boolean existsByUserIdAndUnitId(UUID userId, UUID unitId);

    @Query("""
        SELECT a.user FROM UserUnitAssignment a
        JOIN UserTenantRole r ON r.user = a.user AND r.tenant.id = a.tenantId
        WHERE a.unit.id = :unitId
          AND a.tenantId = :tenantId
          AND r.role = :role
          AND r.active = true
        """)
    Page<User> findUsersByUnitIdAndTenantIdAndRole(UUID unitId, UUID tenantId, TenantRole role, Pageable pageable);
}
