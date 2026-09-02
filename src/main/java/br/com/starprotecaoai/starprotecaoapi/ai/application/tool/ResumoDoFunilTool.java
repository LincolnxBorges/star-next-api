package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationFunnelService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.QuotationFunnel;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DateRange;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.time.ZoneId;
import java.util.Set;

/**
 * Tool de LEITURA: "como está meu funil?". Delega ao {@code QuotationFunnelService} — o mesmo módulo que
 * o painel usa, o que é o ponto: o número que a IA narra e o número que o gestor vê na tela saem da
 * mesma função.
 *
 * <p>Antes, esta tool reimplementava a aritmética do {@code DashboardService} (com um comentário
 * admitindo "espelha DashboardService") e refazia à mão o encadeamento de escopo vendedor &gt; unidade
 * &gt; operadora. As duas coisas viraram uma chamada só; o que sobra aqui é o que de fato é da tool:
 * interpretar o período em linguagem de conversa e projetar o payload que o modelo narra.
 */
@Component
@RequiredArgsConstructor
public class ResumoDoFunilTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "resumo_do_funil",
            "Resumo do funil de cotações no período: contagem por status (pendente/aprovada/rejeitada/"
                    + "expirada/convertida) e taxa de conversão. Use para 'como está meu funil?'. "
                    + "Parâmetro period aceita: " + AiPeriod.ACCEPTED + " (default semana).",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT, ScopeKind.TENANT),
            ToolNature.READ,
            8_000,
            java.time.Duration.ofSeconds(30));

    private final QuotationFunnelService quotationFunnelService;

    /** Fuso de negócio — mesma propriedade do {@code DashboardService} para casar as janelas. */
    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return ResumoDoFunilParams.class;
    }

    @Override
    public Object execute(EffectiveScope scope, Object paramsObj) {
        ResumoDoFunilParams params = (ResumoDoFunilParams) paramsObj;
        AiPeriod period = AiPeriod.parse(params.period(), AiPeriod.SEMANA);
        ZoneId zone = ZoneId.of(businessZone);

        // Em escopo TENANT o unitId é null por construção (AiRequestScope), e é assim que o service
        // entende "a operadora inteira" — o ramo não precisa ser escrito aqui.
        QuotationFunnel funnel = quotationFunnelService.inPeriod(
                scope.tenantId(),
                scope.unitId(),
                scope.sellerId(),
                new DateRange(period.start(zone), period.end(zone)));

        return new FunnelResult(period.label(), funnel.total(), funnel.byStatusNames(), funnel.conversionRate());
    }
}
