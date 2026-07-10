package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;
import java.util.Collection;
import java.util.Optional;
import java.util.UUID;

public interface UnitRepository extends JpaRepository<Unit, UUID> {
    Optional<Unit> findByIdAndTenantId(UUID id, UUID tenantId);
    Optional<Unit> findByIdAndActive(UUID id, boolean active);
    boolean existsByIdAndTenantId(UUID id, UUID tenantId);
    Page<Unit> findAllByTenantIdAndActive(UUID tenantId, boolean active, Pageable pageable);
    // Listagem escopada às unidades do usuário (unit_ids do JWT) para roles MANAGER/SELLER.
    Page<Unit> findAllByTenantIdAndActiveAndIdIn(UUID tenantId, boolean active, Collection<UUID> ids, Pageable pageable);
    Optional<Unit> findBySlugAndTenantId(String slug, UUID tenantId);
    boolean existsBySlugAndTenantId(String slug, UUID tenantId);
    Optional<Unit> findBySlugAndActive(String slug, boolean active);

    /**
     * Carrega a Unit com o Tenant via JOIN FETCH. Usado no processamento do webhook do WhatsApp,
     * que roda fora de transação (open-in-view=false) e acessa campos do tenant (appSecret, flowId,
     * accessToken) — sem o fetch eager isso lançaria LazyInitializationException.
     */
    @Query("SELECT u FROM Unit u JOIN FETCH u.tenant "
            + "WHERE u.whatsappPhoneNumberId = :phoneNumberId AND u.whatsappEnabled = true")
    Optional<Unit> findByWhatsappPhoneNumberIdWithTenant(@Param("phoneNumberId") String phoneNumberId);
}
