package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.PublicTenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.TenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.UserTenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.enums.TenantRole;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserTenantRoleRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.HostnameRules;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service.WhatsAppFlowTemplateService;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.text.Normalizer;

import static br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer.blankToNull;
import java.util.List;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class TenantService {

    private final TenantRepository tenantRepository;
    private final UserRepository userRepository;
    private final UserTenantRoleRepository userTenantRoleRepository;
    private final WhatsAppFlowTemplateService whatsAppFlowTemplateService;

    @Transactional
    public TenantResponse create(CreateTenantRequest request, UUID ownerId) {
        var user = userRepository.findById(ownerId)
                .orElseThrow(() -> new EntityNotFoundException("User not found"));

        String slug = generateSlug(request.name());
        if (tenantRepository.existsBySlug(slug)) {
            slug = slug + "-" + UUID.randomUUID().toString().substring(0, 8);
        }

        Tenant tenant = Tenant.builder()
                .slug(slug)
                .name(request.name())
                .logoUrl(request.logoUrl())
                .primaryColor(request.primaryColor())
                .ownerId(ownerId)
                .active(true)
                .build();
        tenant = tenantRepository.save(tenant);

        UserTenantRole ownerRole = UserTenantRole.builder()
                .user(user)
                .tenant(tenant)
                .role(TenantRole.OWNER)
                .active(true)
                .build();
        userTenantRoleRepository.save(ownerRole);

        return toResponse(tenant);
    }

    @Transactional(readOnly = true)
    public TenantResponse getById(UUID tenantId) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        return toResponse(tenant);
    }

    /**
     * Variante para o PLATFORM_ADMIN: busca sem o filtro {@code active=true}, de modo que o admin
     * consiga abrir o detalhe de um tenant desativado (consistente com {@code listAll}/{@code adminUpdate},
     * que já enxergam inativos). O filtro por ativo fica só na rota de tenant-user ({@link #getById}).
     */
    @Transactional(readOnly = true)
    public TenantResponse adminGetById(UUID tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        return toResponse(tenant);
    }

    @Transactional(readOnly = true)
    public PublicTenantResponse getBySlug(String slug) {
        Tenant tenant = tenantRepository.findBySlug(slug)
                .filter(Tenant::isActive)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        return toPublicResponse(tenant);
    }

    @Transactional(readOnly = true)
    public PublicTenantResponse getByDomain(String domain) {
        Tenant tenant = tenantRepository.findByCustomDomain(domain)
                .filter(Tenant::isActive)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        return toPublicResponse(tenant);
    }

    @Transactional(readOnly = true)
    public List<TenantResponse> getMyTenants(UUID userId) {
        return userTenantRoleRepository.findAllByUserId(userId).stream()
                .filter(UserTenantRole::isActive)
                .map(UserTenantRole::getTenant)
                .filter(Tenant::isActive)
                .map(this::toResponse)
                .toList();
    }

    @Transactional
    public TenantResponse update(UUID tenantId, UpdateTenantRequest request) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));

        applyOwnerEditableFields(tenant, request);

        tenant = tenantRepository.save(tenant);
        return toResponse(tenant);
    }

    @Transactional
    public void delete(UUID tenantId) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        tenant.setActive(false);
        tenantRepository.save(tenant);
    }

    /**
     * Desativação pelo PLATFORM_ADMIN: busca sem o filtro {@code active=true}, tornando a operação
     * idempotente (desativar um tenant já inativo é no-op, 204 em vez de 404), consistente com
     * {@link #adminGetById}. O filtro por ativo fica só na rota de tenant-user ({@link #delete}).
     */
    @Transactional
    public void adminDelete(UUID tenantId) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
        tenant.setActive(false);
        tenantRepository.save(tenant);
    }

    @Transactional(readOnly = true)
    public Page<TenantResponse> listAll(String search, Pageable pageable) {
        Page<Tenant> tenants = (search != null && !search.isBlank())
                ? tenantRepository.searchByNameOrSlug(search.trim(), pageable)
                : tenantRepository.findAll(pageable);
        return tenants.map(this::toResponse);
    }

    @Transactional
    public TenantResponse adminUpdate(UUID tenantId, UpdateTenantRequest request) {
        Tenant tenant = tenantRepository.findById(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));

        applyOwnerEditableFields(tenant, request);

        // Exclusivos do PLATFORM_ADMIN — ver o Javadoc de applyOwnerEditableFields.
        if (request.customDomain() != null) tenant.setCustomDomain(normalizeCustomDomain(request.customDomain()));
        if (request.active() != null) tenant.setActive(request.active());

        tenant = tenantRepository.save(tenant);
        return toResponse(tenant);
    }

    /**
     * Campos que a própria operadora administra. Compartilhado por {@link #update} (OWNER) e
     * {@link #adminUpdate} (PLATFORM_ADMIN).
     *
     * <h2>Por que este método existe</h2>
     * O {@code update} do OWNER aplicava só nome, logo, cor, pixel e WhatsApp — mas o
     * {@code UpdateTenantRequest} aceita 22 campos. Os outros <b>14</b> respondiam 200 e eram
     * descartados em silêncio: a operadora trocava o próprio telefone, via "salvo", e o valor sumia.
     * Pior no rodapé da landing, onde CNPJ e endereço são exatamente o que ela precisa manter.
     *
     * <h2>O que deliberadamente NÃO está aqui</h2>
     * <ul>
     *   <li><b>{@code customDomain}</b> — exige DNS e certificado que só a plataforma provisiona, e
     *       alimenta a allowlist de CORS ({@code TenantCorsOriginRegistry}, recarga a cada 60s). Um
     *       OWNER apontando o domínio para um valor errado perderia acesso ao próprio painel.</li>
     *   <li><b>{@code active}</b> — desativar o próprio tenant é auto-bloqueio sem volta: este
     *       {@code update} carrega por {@code findByIdAndActive(id, true)}, então o OWNER não
     *       conseguiria reverter.</li>
     * </ul>
     */
    private void applyOwnerEditableFields(Tenant tenant, UpdateTenantRequest request) {
        if (request.name() != null) tenant.setName(request.name());
        if (request.logoUrl() != null) tenant.setLogoUrl(request.logoUrl());
        if (request.primaryColor() != null) tenant.setPrimaryColor(request.primaryColor());
        if (request.cnpj() != null) tenant.setCnpj(blankToNull(request.cnpj()));
        if (request.phone() != null) tenant.setPhone(blankToNull(request.phone()));
        if (request.email() != null) tenant.setEmail(blankToNull(request.email()));
        if (request.addressStreet() != null) tenant.setAddressStreet(request.addressStreet());
        if (request.addressNumber() != null) tenant.setAddressNumber(request.addressNumber());
        if (request.addressComplement() != null) tenant.setAddressComplement(request.addressComplement());
        if (request.addressNeighborhood() != null) tenant.setAddressNeighborhood(request.addressNeighborhood());
        if (request.addressCity() != null) tenant.setAddressCity(request.addressCity());
        if (request.addressState() != null) tenant.setAddressState(request.addressState());
        if (request.addressCep() != null) tenant.setAddressCep(request.addressCep());
        if (request.emailFromAddress() != null) tenant.setEmailFromAddress(blankToNull(request.emailFromAddress()));
        if (request.emailFromName() != null) tenant.setEmailFromName(blankToNull(request.emailFromName()));
        applyAdPixelConfig(tenant, request);
        applyWhatsAppConfig(tenant, request);
    }

    /**
     * Canoniza o domínio customizado antes de gravar. Desde que ele passou a compor a allowlist de
     * CORS ({@code TenantCorsOriginRegistry} monta {@code "https://app." + domínio}), divergência de
     * caixa ou um espaço colado no fim significam cliente com o front bloqueado e nenhuma pista
     * óbvia no log — o valor precisa estar canônico no banco, não só na leitura.
     *
     * <p>Vazio/branco continua sendo o contrato do painel para limpar o domínio.
     *
     * <p>A validação repete a do {@code @Pattern} do DTO de propósito: defesa em profundidade para
     * caminhos que não passam pelo Bean Validation (chamada interna, DTO alterado no futuro).
     * {@code IllegalArgumentException} é o que o {@code GlobalExceptionHandler} mapeia para 400.
     */
    private static String normalizeCustomDomain(String raw) {
        if (raw.isBlank()) return null;
        String normalized = HostnameRules.normalize(raw);
        if (normalized == null) {
            throw new IllegalArgumentException("Domínio customizado inválido: " + raw);
        }
        return normalized;
    }

    /**
     * Registra o Flow JSON na WABA do tenant e salva o flowId retornado.
     * Pré-requisito: whatsappWabaId e whatsappAccessToken devem estar configurados.
     * O Flow é criado em DRAFT — o admin deve revisá-lo e publicá-lo no Meta Flow Builder.
     */
    @Transactional
    public TenantResponse registerWhatsAppFlow(UUID tenantId) {
        Tenant tenant = tenantRepository.findByIdAndActive(tenantId, true)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));

        // Config faltante é erro de entrada do usuário → 400 (IllegalArgumentException), não 409/500.
        if (tenant.getWhatsappWabaId() == null || tenant.getWhatsappWabaId().isBlank()) {
            throw new IllegalArgumentException("Configure whatsappWabaId antes de registrar o Flow");
        }
        if (tenant.getWhatsappAccessToken() == null || tenant.getWhatsappAccessToken().isBlank()) {
            throw new IllegalArgumentException("Configure whatsappAccessToken antes de registrar o Flow");
        }

        String flowId = whatsAppFlowTemplateService.registerAndUploadFlow(
                tenant.getWhatsappWabaId(),
                tenant.getWhatsappAccessToken(),
                tenant.getName());

        tenant.setWhatsappFlowId(flowId);
        tenant = tenantRepository.save(tenant);
        return toResponse(tenant);
    }

    /**
     * Pixel de anúncio da landing. Fica junto do WhatsApp na aplicação do update por ser o mesmo tipo
     * de coisa — config de integração que o OWNER preenche no self-service, disponível tanto no
     * {@link #update} do tenant quanto no {@link #adminUpdate}.
     */
    private void applyAdPixelConfig(Tenant tenant, UpdateTenantRequest request) {
        if (request.metaPixelId() != null)
            tenant.setMetaPixelId(request.metaPixelId().isBlank() ? null : request.metaPixelId());
        if (request.gaMeasurementId() != null)
            tenant.setGaMeasurementId(request.gaMeasurementId().isBlank() ? null : request.gaMeasurementId());
    }

    private void applyWhatsAppConfig(Tenant tenant, UpdateTenantRequest request) {
        if (request.whatsappWabaId() != null)
            tenant.setWhatsappWabaId(request.whatsappWabaId().isBlank() ? null : request.whatsappWabaId());
        if (request.whatsappFlowId() != null)
            tenant.setWhatsappFlowId(request.whatsappFlowId().isBlank() ? null : request.whatsappFlowId());
        if (request.whatsappAccessToken() != null)
            tenant.setWhatsappAccessToken(request.whatsappAccessToken().isBlank() ? null : request.whatsappAccessToken());
        if (request.whatsappAppSecret() != null)
            tenant.setWhatsappAppSecret(request.whatsappAppSecret().isBlank() ? null : request.whatsappAppSecret());
    }

    private PublicTenantResponse toPublicResponse(Tenant tenant) {
        return new PublicTenantResponse(
                tenant.getId(),
                tenant.getSlug(),
                tenant.getName(),
                tenant.getLogoUrl(),
                tenant.getPrimaryColor(),
                tenant.getCustomDomain()
        );
    }

    private TenantResponse toResponse(Tenant tenant) {
        return new TenantResponse(
                tenant.getId(), tenant.getSlug(), tenant.getName(),
                tenant.getLogoUrl(), tenant.getPrimaryColor(),
                tenant.getCustomDomain(),
                tenant.getCnpj(), tenant.getPhone(), tenant.getEmail(),
                tenant.getAddressStreet(), tenant.getAddressNumber(),
                tenant.getAddressComplement(), tenant.getAddressNeighborhood(),
                tenant.getAddressCity(), tenant.getAddressState(), tenant.getAddressCep(),
                tenant.getEmailFromAddress(), tenant.getEmailFromName(),
                tenant.getOwnerId(), tenant.isActive(), tenant.getCreatedAt(),
                tenant.getMetaPixelId(), tenant.getGaMeasurementId(),
                tenant.getWhatsappWabaId(),
                tenant.getWhatsappFlowId(),
                tenant.getWhatsappAccessToken() != null && !tenant.getWhatsappAccessToken().isBlank(),
                tenant.getWhatsappAppSecret() != null && !tenant.getWhatsappAppSecret().isBlank()
        );
    }

    private String generateSlug(String name) {
        String normalized = Normalizer.normalize(name, Normalizer.Form.NFD);
        String slug = normalized
                .replaceAll("[\\p{InCombiningDiacriticalMarks}]", "")
                .toLowerCase()
                .replaceAll("[^a-z0-9\\s-]", "")
                .replaceAll("[\\s]+", "-")
                .replaceAll("-+", "-")
                .replaceAll("^-|-$", "");
        // Nome sem caracteres latinos (ex.: "中文公司") produziria slug vazio, quebrando a resolução
        // por slug no white-label. Cai num fallback; o caller garante unicidade (append de UUID).
        return slug.isBlank() ? "tenant" : slug;
    }
}
