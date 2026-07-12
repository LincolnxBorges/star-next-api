package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Captura e VALIDA o {@link AiRequestScope} na thread do request — antes de abrir qualquer stream.
 * Reusa o mesmo {@code TenantAccessValidator} dos controllers (isolamento/RBAC não são herdados dos
 * services): a validação acontece aqui, uma vez, e o escopo congelado viaja explícito às tools.
 *
 * <p>Note que esta classe NÃO toca {@code TenantContextHolder}/{@code SecurityContextHolder}
 * diretamente (o {@code ArchUnit} proíbe no pacote {@code ai..}); ela recebe o principal já resolvido
 * pelo Spring ({@code @AuthenticationPrincipal}) e delega a leitura do ThreadLocal ao validator shared.
 */
@Component
@RequiredArgsConstructor
public class AiScopeFactory {

    private final TenantAccessValidator tenantAccessValidator;
    private final SellerRepository sellerRepository;

    /**
     * @param user       principal autenticado do request
     * @param unitId     unidade ativa enviada pelo front (obrigatória quando {@code tenantWide == false})
     * @param tenantWide visão do tenant inteiro — só OWNER/ADMIN (toggle "Todas as unidades")
     */
    public AiRequestScope capture(CustomUserDetails user, UUID unitId, boolean tenantWide) {
        UUID tenantId = user.getTenantId();
        if (user.isPlatformAdmin() || tenantId == null) {
            // PLATFORM_ADMIN cruza tenants (validateUnitAccess dá early-return p/ ele) — não é persona de
            // operadora. IA v1 atende só usuário de tenant. Gate pela flag, não só por tenantId null.
            throw new AccessDeniedException("O assistente de IA exige um usuário vinculado a um tenant");
        }
        String role = user.getRole();

        ScopeKind scopeKind;
        UUID resolvedUnitId;
        if (tenantWide) {
            tenantAccessValidator.validateTenantWideAccess(tenantId); // só OWNER/ADMIN passam
            scopeKind = ScopeKind.TENANT;
            resolvedUnitId = null;
        } else {
            if (unitId == null) {
                throw new IllegalArgumentException("unitId é obrigatório para escopo de unidade");
            }
            tenantAccessValidator.validateUnitAccess(tenantId, unitId);
            scopeKind = ScopeKind.UNIT;
            resolvedUnitId = unitId;
        }

        UUID sellerId = null;
        if ("SELLER".equals(role)) {
            // SELLER é adicionalmente restrito aos próprios registros — resolve o vendedor uma vez.
            sellerId = sellerRepository.findByUserIdAndTenantId(user.getUserId(), tenantId)
                    .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                    .getId();
        }

        return new AiRequestScope(tenantId, resolvedUnitId, scopeKind, user.getUserId(), role, sellerId);
    }
}
