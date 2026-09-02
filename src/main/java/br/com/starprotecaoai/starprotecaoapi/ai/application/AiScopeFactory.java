package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import lombok.RequiredArgsConstructor;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.stereotype.Component;

import java.util.UUID;

/**
 * Captura e VALIDA o {@link AiRequestScope} na thread do request — antes de abrir qualquer stream.
 *
 * <p>É um <b>wrapper fino sobre o {@link DataScopeResolver}</b>: o recorte de dados de uma conversa é o
 * mesmo do painel, e a IA não tem regra de escopo própria. O que sobra aqui é o que de fato é deste
 * módulo — a recusa de {@code PLATFORM_ADMIN} (regra de produto da v1), o toggle tenant-wide, e a
 * identidade que o gateway audita e o LLM jamais vê.
 *
 * <p>Note que esta classe NÃO toca {@code TenantContextHolder}/{@code SecurityContextHolder}
 * diretamente (o {@code ArchUnit} proíbe no pacote {@code ai..}); ela recebe o principal já resolvido
 * pelo Spring ({@code @AuthenticationPrincipal}) e delega a leitura do ThreadLocal ao resolver shared.
 */
@Component
@RequiredArgsConstructor
public class AiScopeFactory {

    private final DataScopeResolver dataScopeResolver;

    /**
     * @param user       principal autenticado do request
     * @param unitId     unidade ativa enviada pelo front (obrigatória quando {@code tenantWide == false})
     * @param tenantWide visão do tenant inteiro — só OWNER/ADMIN (toggle "Todas as unidades")
     */
    public AiRequestScope capture(CustomUserDetails user, UUID unitId, boolean tenantWide) {
        UUID tenantId = user.getTenantId();
        if (user.isPlatformAdmin() || tenantId == null) {
            // PLATFORM_ADMIN cruza tenants (o validator dá early-return p/ ele) — não é persona de
            // operadora. IA v1 atende só usuário de tenant. Regra de produto DESTE módulo: por isso
            // ela mora aqui, e não no DataScopeResolver, que serve o painel inteiro.
            throw new AccessDeniedException("O assistente de IA exige um usuário vinculado a um tenant");
        }
        if (!tenantWide && unitId == null) {
            throw new IllegalArgumentException("unitId é obrigatório para escopo de unidade");
        }

        // O recorte de dados é o MESMO do painel — a IA não tem uma regra de escopo própria.
        DataScope data = tenantWide
                ? dataScopeResolver.forTenantWide(tenantId, user)
                : dataScopeResolver.forUnit(tenantId, unitId, user);

        // O que é só da IA: a identidade, que o gateway audita e o LLM jamais vê.
        return new AiRequestScope(data.tenantId(), data.unitId(), data.scopeKind(),
                user.getUserId(), user.getRole(), data.sellerId());
    }
}
