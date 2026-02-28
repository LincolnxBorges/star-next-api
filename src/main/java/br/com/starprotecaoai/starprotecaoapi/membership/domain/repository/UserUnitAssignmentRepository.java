package br.com.starprotecaoai.starprotecaoapi.membership.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.membership.domain.entity.UserUnitAssignment;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserUnitAssignmentRepository extends JpaRepository<UserUnitAssignment, UUID> {
    List<UserUnitAssignment> findAllByUserIdAndTenantId(UUID userId, UUID tenantId);
    Optional<UserUnitAssignment> findByUserIdAndUnitId(UUID userId, UUID unitId);
    boolean existsByUserIdAndUnitId(UUID userId, UUID unitId);
}
