package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationContext;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Optional;
import java.util.UUID;

/**
 * Traduz um {@code unitId} no {@link NotificationContext} completo, numa transação curta.
 *
 * <p><b>Onde mora o lookup sem violar "listener só usa dados do evento":</b> ele não vai para o
 * listener. Os listeners continuam repassando apenas {@code event.tenantId()}/{@code event.unitId()};
 * quem chama este resolver é o {@code NotificationDispatcher} — um {@code @Service}, que
 * legitimamente abre transações. A regra do listener permanece literalmente verdadeira. É a mesma
 * solução que o {@code WhatsAppWebhookService} já usa fora de request com {@code open-in-view=false}.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class NotificationContextResolver {

    private final UnitRepository unitRepository;

    /**
     * @return o contexto materializado, ou {@link Optional#empty()} se a unidade não existe mais —
     *         caso em que a notificação é falha <b>permanente</b>: retentar não faz a unidade voltar.
     */
    @Transactional(readOnly = true)
    public Optional<NotificationContext> resolve(UUID unitId) {
        return unitRepository.findByIdWithTenant(unitId).map(this::toContext);
    }

    private NotificationContext toContext(Unit unit) {
        Tenant tenant = unit.getTenant();
        return new NotificationContext(
                tenant.getId(),
                tenant.getName(),
                tenant.getLogoUrl(),
                tenant.getPrimaryColor(),
                tenant.getEmailFromAddress(),
                tenant.getEmailFromName(),
                unit.getId(),
                unit.getName(),
                // Contato da unidade (V51) com fallback para o do tenant: o rodapé do e-mail precisa
                // dizer para onde o associado liga, e unidade sem telefone cadastrado é comum.
                firstNonBlank(unit.getPhone(), tenant.getPhone()),
                firstNonBlank(unit.getEmail(), tenant.getEmail()),
                postalAddress(unit, tenant),
                tenant.getCnpj(),
                unit.getWhatsappPhoneNumberId(),
                tenant.getWhatsappAccessToken(),
                unit.isWhatsappEnabled());
    }

    private static String firstNonBlank(String preferred, String fallback) {
        return (preferred != null && !preferred.isBlank()) ? preferred : fallback;
    }

    /**
     * Endereço do rodapé: {@code "Av. Francisco Glicério, 1200 · Campinas/SP"}.
     *
     * <p>Prefere o da unidade — o associado recebe o e-mail da filial com que ele fala. Só cai no
     * endereço do tenant quando a unidade não tem logradouro cadastrado, e monta apenas com as partes
     * presentes: endereço incompleto vira uma linha mais curta, nunca {@code "null/null"} no rodapé de
     * um e-mail com a marca do cliente.
     */
    private static String postalAddress(Unit unit, Tenant tenant) {
        if (unit.getAddress() != null && !unit.getAddress().isBlank()) {
            return join(unit.getAddress(), cityState(unit.getCity(), unit.getState()));
        }
        String tenantStreet = join(tenant.getAddressStreet(), tenant.getAddressNumber(), ", ");
        return join(tenantStreet, cityState(tenant.getAddressCity(), tenant.getAddressState()));
    }

    private static String cityState(String city, String state) {
        if (city == null || city.isBlank()) {
            return null;
        }
        return (state == null || state.isBlank()) ? city.trim() : city.trim() + "/" + state.trim();
    }

    private static String join(String left, String right) {
        return join(left, right, " · ");
    }

    private static String join(String left, String right, String separator) {
        boolean hasLeft = left != null && !left.isBlank();
        boolean hasRight = right != null && !right.isBlank();
        if (hasLeft && hasRight) {
            return left.trim() + separator + right.trim();
        }
        if (hasLeft) {
            return left.trim();
        }
        return hasRight ? right.trim() : null;
    }
}
