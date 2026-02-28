package br.com.starprotecaoai.starprotecaoapi.membership.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.membership.domain.entity.UserTenantRole;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface UserTenantRoleRepository extends JpaRepository<UserTenantRole, UUID> {
    Optional<UserTenantRole> findByUserIdAndTenantId(UUID userId, UUID tenantId);
    Page<UserTenantRole> findAllByTenantId(UUID tenantId, Pageable pageable);
    List<UserTenantRole> findAllByUserId(UUID userId);
    boolean existsByUserIdAndTenantId(UUID userId, UUID tenantId);
}
