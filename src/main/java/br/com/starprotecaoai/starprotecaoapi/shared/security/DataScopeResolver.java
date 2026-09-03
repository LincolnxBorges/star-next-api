package br.com.starprotecaoai.starprotecaoapi.shared.security;

import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Traduz "quem está pedindo" em {@link DataScope} — o único lugar do sistema que sabe a regra
 * <b>vendedor &gt; unidade &gt; operadora</b>.
 *
 * <p>Antes, essa regra não tinha casa: sete services repetiam o mesmo {@code resolveSellerIdOrThrow}
 * (corpo idêntico, mensagem idêntica) e cada um redecidia, com um {@code if} sobre o papel, se
 * filtrava por vendedor. O {@code AiScopeFactory} tinha a oitava cópia.
 *
 * <p><b>Valida e resolve na mesma chamada</b>, de propósito. No {@code DashboardController} as duas
 * coisas já eram uma só — escolher qual dos três validadores chamar <i>é</i> escolher o escopo — e
 * separá-las obrigaria o handler a derivar o tipo de escopo para escolher o validador e o resolver a
 * derivar de novo para montar o {@code DataScope}: a mesma decisão tomada duas vezes. Um resolver que
 * devolvesse escopo para uma unidade que o usuário não pode ver seria um footgun criado de propósito.
 *
 * <p><b>O {@code tenantId} vem do path</b>, legitimado pelo {@link TenantAccessValidator} — é o que já
 * acontecia. A regra da casa ("nunca confie no {@code tenantId} do path") significa <i>nunca sem
 * validar</i>, e aqui a validação é garantida por construção. {@code PLATFORM_ADMIN} segue operando no
 * tenant do path pelo early-return do validador.
 *
 * <p>Chame na <b>primeira linha do handler</b>, no lugar do {@code tenantAccessValidator} — a chamada
 * é explícita, e não um {@code HandlerMethodArgumentResolver}, porque esconder uma fronteira de
 * segurança numa anotação tira dela justamente o que a torna auditável por grep.
 */
@Component
@RequiredArgsConstructor
public class DataScopeResolver {

    private static final String SELLER = "SELLER";

    private final TenantAccessValidator tenantAccessValidator;
    private final SellerRepository sellerRepository;

    /**
     * Escopo de um handler namespaced por unidade ({@code /tenants/{t}/units/{u}/...}) — o caso comum.
     * Valida o acesso à unidade e devolve o recorte do solicitante dentro dela: os próprios registros,
     * se ele for vendedor; a unidade inteira, caso contrário.
     */
    public DataScope forUnit(UUID tenantId, UUID unitId, CustomUserDetails user) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        UUID sellerId = isSeller(user) ? resolveSellerIdOrThrow(tenantId, user) : null;
        return sellerId != null
                ? DataScope.ofSeller(tenantId, unitId, sellerId)
                : DataScope.ofUnit(tenantId, unitId);
    }

    /**
     * Escopo de um handler cuja unidade é <b>opcional</b> (o painel): sem unidade, o recorte é a
     * operadora inteira — e é justamente esse ramo que precisa ser gateado, porque permiti-lo a um
     * papel escopado por unidade seria escalonamento de privilégio.
     *
     * <p>Um vendedor sem unidade não cai no ramo tenant-wide: ele enxerga os próprios registros em
     * todas as unidades, que é bem mais estreito do que a operadora inteira.
     */
    public DataScope forUnitOrTenant(UUID tenantId, UUID unitId, CustomUserDetails user) {
        if (unitId != null) {
            return forUnit(tenantId, unitId, user);
        }
        if (isSeller(user)) {
            tenantAccessValidator.validateAccess(tenantId);
            return new DataScope(tenantId, null, ScopeKind.TENANT, resolveSellerIdOrThrow(tenantId, user));
        }
        return forTenantWide(tenantId, user);
    }

    /** Visão explícita da operadora inteira — só OWNER/ADMIN passam pelo validador. */
    public DataScope forTenantWide(UUID tenantId, CustomUserDetails user) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return DataScope.ofTenant(tenantId);
    }

    private static boolean isSeller(CustomUserDetails user) {
        return user != null && SELLER.equals(user.getRole());
    }

    /**
     * O lookup que estava copiado em oito lugares. Falha alto: um usuário com papel SELLER e sem
     * registro de vendedor é dado inconsistente, e devolver "sem escopo" ali seria devolver tudo.
     */
    private UUID resolveSellerIdOrThrow(UUID tenantId, CustomUserDetails user) {
        return sellerRepository.findByUserIdAndTenantId(user.getUserId(), tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }
}
