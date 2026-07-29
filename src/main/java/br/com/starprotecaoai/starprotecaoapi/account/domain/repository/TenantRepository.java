package br.com.starprotecaoai.starprotecaoapi.account.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

public interface TenantRepository extends JpaRepository<Tenant, UUID> {
    Optional<Tenant> findBySlug(String slug);
    Optional<Tenant> findByCustomDomain(String customDomain);
    Optional<Tenant> findByIdAndActive(UUID id, boolean active);
    boolean existsBySlug(String slug);

    @Query("SELECT t FROM Tenant t WHERE " +
           "LOWER(t.name) LIKE LOWER(CONCAT('%', :search, '%')) " +
           "OR LOWER(t.slug) LIKE LOWER(CONCAT('%', :search, '%'))")
    Page<Tenant> searchByNameOrSlug(String search, Pageable pageable);

    /**
     * Domínios customizados dos tenants ATIVOS — alimenta a allowlist de CORS
     * ({@code TenantCorsOriginRegistry}), que é o que dispensa um redeploy a cada cliente novo.
     *
     * <p>Projeção de {@code String} em vez da entidade de propósito: o refresh roda num job de fundo,
     * fora de transação de request, e com {@code open-in-view=false} carregar {@code Tenant} traria
     * os {@code @OneToMany} de units/members sem nenhuma necessidade.
     *
     * <p>O filtro por {@code active} espelha o critério de {@code TenantService.getByDomain}, que já
     * faz {@code .filter(Tenant::isActive)} — tenant desativado não resolve por domínio nem ganha CORS.
     *
     * <p><b>Query global, sem escopo por tenant — e isso é intencional.</b> O invariante de escopar
     * toda leitura vale para recurso <em>dentro</em> de um tenant; {@code Tenant} é a raiz do escopo,
     * não um recurso dele (mesma categoria de {@link #findBySlug} e {@link #findByCustomDomain}, que
     * já são globais e servem rotas públicas). Além disso, o consumidor roda num job de fundo, sem
     * usuário nem {@code TenantContextHolder}, e o resultado — só hostnames — nunca é serializado
     * numa resposta: fica em memória alimentando a decisão de CORS.
     */
    @Query("SELECT t.customDomain FROM Tenant t WHERE t.active = true AND t.customDomain IS NOT NULL")
    List<String> findActiveCustomDomains();
}
