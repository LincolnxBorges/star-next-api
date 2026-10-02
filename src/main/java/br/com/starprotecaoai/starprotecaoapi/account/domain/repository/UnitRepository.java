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
    boolean existsByIdAndTenantId(UUID id, UUID tenantId);
    Page<Unit> findAllByTenantIdAndActive(UUID tenantId, boolean active, Pageable pageable);
    // Tela de gestão de unidades (OWNER/ADMIN): inclui as desativadas para permitir reativá-las.
    Page<Unit> findAllByTenantId(UUID tenantId, Pageable pageable);
    // Listagem escopada às unidades do usuário (unit_ids do JWT) para roles MANAGER/SELLER.
    Page<Unit> findAllByTenantIdAndActiveAndIdIn(UUID tenantId, boolean active, Collection<UUID> ids, Pageable pageable);
    Optional<Unit> findBySlugAndTenantId(String slug, UUID tenantId);
    boolean existsBySlugAndTenantId(String slug, UUID tenantId);

    /**
     * Resolve a unidade do funil PÚBLICO por slug, dentro de um tenant.
     *
     * <p>Substitui o antigo {@code findBySlugAndActive(slug, active)}, deletado deliberadamente: o
     * slug só é único <em>por tenant</em> ({@code UNIQUE (tenant_id, slug)}, V30). Sem o tenant no
     * filtro, dois clientes com uma unidade {@code matriz} faziam o lookup resolver para o tenant
     * errado em silêncio (ou estourar {@code IncorrectResultSizeDataAccessException} → 500). Enquanto
     * o método existisse, alguém voltaria a chamá-lo — remover é o que torna o erro impossível, não
     * improvável.
     *
     * <p>Filtra {@code unit.active} <em>e</em> {@code tenant.active}: desativar a filial ou suspender
     * a operadora fecha o funil (404). O {@code JOIN FETCH} traz o tenant na mesma query porque a
     * resposta pública lê nome/logo/cor dele — mesmo motivo de
     * {@link #findByWhatsappPhoneNumberIdWithTenant(String)}.
     */
    @Query("SELECT u FROM Unit u JOIN FETCH u.tenant t "
            + "WHERE u.slug = :slug AND t.id = :tenantId AND u.active = true AND t.active = true")
    Optional<Unit> findActiveBySlugAndActiveTenant(@Param("slug") String slug, @Param("tenantId") UUID tenantId);

    /**
     * Mesma resolução por id, para os passos 2 e 3 do funil público. Substitui
     * {@code findByIdAndActive(unitId, active)} — que também não conhecia tenant e permitia injetar
     * lead anônimo em qualquer unidade ativa da plataforma a partir de um UUID vazado.
     */
    @Query("SELECT u FROM Unit u JOIN FETCH u.tenant t "
            + "WHERE u.id = :unitId AND t.id = :tenantId AND u.active = true AND t.active = true")
    Optional<Unit> findActiveByIdAndActiveTenant(@Param("unitId") UUID unitId, @Param("tenantId") UUID tenantId);

    /**
     * Carrega a Unit com o Tenant via JOIN FETCH. Usado no processamento do webhook do WhatsApp,
     * que roda fora de transação (open-in-view=false) e acessa campos do tenant (appSecret, flowId,
     * accessToken) — sem o fetch eager isso lançaria LazyInitializationException.
     */
    @Query("SELECT u FROM Unit u JOIN FETCH u.tenant "
            + "WHERE u.whatsappPhoneNumberId = :phoneNumberId AND u.whatsappEnabled = true")
    Optional<Unit> findByWhatsappPhoneNumberIdWithTenant(@Param("phoneNumberId") String phoneNumberId);

    /**
     * Resolve Unit + Tenant para montar o contexto de uma notificação, no mesmo padrão de
     * {@link #findByWhatsappPhoneNumberIdWithTenant(String)}: o dispatcher roda em thread {@code @Async}
     * com {@code open-in-view=false} e lê nome, logo, cor e remetente do tenant — sem o {@code JOIN
     * FETCH} isso seria {@code LazyInitializationException}.
     *
     * <p>⚠️ Deliberadamente <b>sem</b> filtrar {@code active}, ao contrário de
     * {@link #findActiveByIdAndActiveTenant(UUID, UUID)}: cancelar o contrato de uma unidade
     * desativada ainda precisa avisar o associado. O efeito colateral é que suspender um tenant
     * inadimplente não silencia os e-mails com a marca dele — se um dia isso incomodar, o filtro entra
     * aqui em uma linha.
     */
    @Query("SELECT u FROM Unit u JOIN FETCH u.tenant WHERE u.id = :unitId")
    Optional<Unit> findByIdWithTenant(@Param("unitId") UUID unitId);
}
