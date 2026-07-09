package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import java.util.Optional;
import java.util.UUID;

public interface UnitRepository extends JpaRepository<Unit, UUID> {
    Optional<Unit> findByIdAndTenantId(UUID id, UUID tenantId);
    boolean existsByIdAndTenantId(UUID id, UUID tenantId);
    Page<Unit> findAllByTenantIdAndActive(UUID tenantId, boolean active, Pageable pageable);
    Optional<Unit> findBySlugAndTenantId(String slug, UUID tenantId);
    boolean existsBySlugAndTenantId(String slug, UUID tenantId);
    Optional<Unit> findBySlugAndActive(String slug, boolean active);

    Optional<Unit> findByWhatsappPhoneNumberIdAndWhatsappEnabledTrue(String whatsappPhoneNumberId);
}
