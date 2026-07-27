package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.PageRequest;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.ZoneId;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Tool de LEITURA "onde estão minhas oportunidades de fechar?". Reúne, por urgência, cotações APROVADAS
 * (paradas, prontas para converter) + PENDENTES a expirar dentro da janela. Query escopada por unidade
 * (e por vendedor para SELLER); usa o índice parcial idx_quotations_expiring (V47).
 */
@Component
@RequiredArgsConstructor
public class OportunidadesTool implements AiTool {

    private static final int MAX_ITEMS = 20;
    private static final int DEFAULT_WITHIN_DAYS = 3;
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    private static final AiToolSpec SPEC = new AiToolSpec(
            "oportunidades",
            "Oportunidades de fechamento, por urgência: cotações APROVADAS (paradas, prontas para converter) "
                    + "mais PENDENTES a expirar. Use para 'onde estão minhas oportunidades?', 'o que vai expirar?', "
                    + "'quais cotações posso fechar?'. Parâmetro withinDays: janela em dias p/ 'a expirar' (default 3).",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            8_000,
            Duration.ofSeconds(30));

    private final QuotationRepository quotationRepository;

    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return OportunidadesParams.class;
    }

    @Override
    @Transactional(readOnly = true) // acessa customer/vehicle (LAZY) de cada cotação
    public Object execute(EffectiveScope scope, Object paramsObj) {
        OportunidadesParams params = (OportunidadesParams) paramsObj;
        int withinDays = parseWithinDays(params.withinDays());
        ZoneId zone = ZoneId.of(businessZone);
        OffsetDateTime now = OffsetDateTime.now();
        OffsetDateTime expiringBefore = LocalDate.now(zone).plusDays(withinDays)
                .atStartOfDay(zone).toOffsetDateTime();

        // Busca MAX+1 para saber se há mais além do limite (sem corte silencioso). O piso `now` exclui cotações
        // já expiradas (que a converter_cotacao recusaria) — nunca há job que mova PENDING/APPROVED p/ EXPIRED.
        PageRequest limit = PageRequest.of(0, MAX_ITEMS + 1);
        List<Quotation> found = scope.isSellerScoped()
                ? quotationRepository.findOpportunitiesForSeller(scope.sellerId(), scope.unitId(), now, expiringBefore, limit)
                : quotationRepository.findOpportunitiesForUnit(scope.unitId(), now, expiringBefore, limit);

        boolean maisDisponiveis = found.size() > MAX_ITEMS;
        List<Quotation> page = maisDisponiveis ? found.subList(0, MAX_ITEMS) : found;

        LocalDate today = LocalDate.now(zone);
        List<OportunidadesResult.Item> items = page.stream()
                .map(q -> toItem(q, today, zone))
                .toList();

        return new OportunidadesResult(items.size(), maisDisponiveis, items);
    }

    private OportunidadesResult.Item toItem(Quotation q, LocalDate today, ZoneId zone) {
        LocalDate expiresDay = q.getExpiresAt().atZoneSameInstant(zone).toLocalDate();
        long diasParaExpirar = ChronoUnit.DAYS.between(today, expiresDay);
        return new OportunidadesResult.Item(
                q.getId().toString(),
                q.getCustomer().getName(),
                q.getVehicle().getPlate(),
                q.getMonthlyFee(),
                q.getStatus().name(),
                q.getExpiresAt(),
                diasParaExpirar);
    }

    private static int parseWithinDays(String raw) {
        if (raw == null) {
            return DEFAULT_WITHIN_DAYS;
        }
        Matcher m = DIGITS.matcher(raw);
        if (!m.find()) {
            return DEFAULT_WITHIN_DAYS;
        }
        try {
            return Math.min(30, Math.max(1, Integer.parseInt(m.group())));
        } catch (NumberFormatException e) {
            return DEFAULT_WITHIN_DAYS;
        }
    }
}
