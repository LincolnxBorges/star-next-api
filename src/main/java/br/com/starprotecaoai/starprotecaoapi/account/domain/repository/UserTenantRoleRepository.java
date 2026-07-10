package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserTenantRoleRepository extends JpaRepository<UserTenantRole, UUID> {
    Optional<UserTenantRole> findByUserIdAndTenantId(UUID userId, UUID tenantId);
    // Escopados a memberships ATIVAS: um usuário "removido" (membership.active=false) não deve mais
    // ser listado nem operável — só a reativação via create() volta a enxergá-lo.
    Optional<UserTenantRole> findByUserIdAndTenantIdAndActiveTrue(UUID userId, UUID tenantId);
    Page<UserTenantRole> findAllByTenantIdAndActiveTrue(UUID tenantId, Pageable pageable);
    Page<UserTenantRole> findAllByTenantId(UUID tenantId, Pageable pageable);
    List<UserTenantRole> findAllByUserId(UUID userId);
    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);
}
