package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.Duration;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Tool de LEITURA composta — "como está a operadora hoje?". Reúne funil + oportunidades + saúde financeira +
 * inadimplência + sinistros em aberto NUMA rodada (¼ do custo de 4 tool-calls; antecipa a Fase 4 proativa).
 *
 * <p><b>Reuso, não reimplementação:</b> delega às tools irmãs já validadas ({@code resumo_do_funil},
 * {@code oportunidades}, {@code saude_financeira}, {@code inadimplentes}) — cada bloco herda o escopo/aritmética
 * de quem é dono dele. <b>Cada bloco respeita o papel:</b> os blocos financeiros só são compostos quando
 * {@code !isSellerScoped()} (SELLER não vê financeiro) — como a tool aceita SELLER no catálogo, o SELLER
 * recebe um briefing reduzido (funil + oportunidades + sinistros dele), sem abrir buraco de RBAC. Chamar as
 * tools irmãs direto é seguro: o gateway já autorizou o briefing e cada bloco reaplica seu próprio escopo.
 */
@Component
@RequiredArgsConstructor
public class BriefingDoDiaTool implements AiTool {

    private static final AiToolSpec SPEC = new AiToolSpec(
            "briefing_do_dia",
            "Retrato consolidado da operadora numa resposta: funil de cotações, oportunidades de fechamento, "
                    + "saúde financeira (caixa/a receber/vencido), inadimplência e sinistros em aberto. Use para "
                    + "'como está a operadora hoje?', 'me dá um resumo geral', 'como estamos esse mês?'. "
                    + "Blocos financeiros aparecem só para gestão (não para vendedor).",
            Set.of("OWNER", "ADMIN", "MANAGER", "SELLER"),
            Set.of(ScopeKind.UNIT),
            ToolNature.READ,
            8_000,
            Duration.ofSeconds(30));

    private final ResumoDoFunilTool funilTool;
    private final OportunidadesTool oportunidadesTool;
    private final SaudeFinanceiraTool saudeFinanceiraTool;
    private final InadimplentesTool inadimplentesTool;
    private final SinistroRepository sinistroRepository;

    @Override
    public AiToolSpec spec() {
        return SPEC;
    }

    @Override
    public Class<?> paramsType() {
        return BriefingDoDiaParams.class;
    }

    @Override
    @Transactional(readOnly = true) // uma tx cobre a composição (blocos com acesso LAZY: oportunidades/inadimplentes)
    public Object execute(EffectiveScope scope, Object paramsObj) {
        FunnelResult funil = (FunnelResult) funilTool.execute(scope, new ResumoDoFunilParams(null));
        OportunidadesResult oportunidades =
                (OportunidadesResult) oportunidadesTool.execute(scope, new OportunidadesParams(null));

        // Blocos financeiros só para gestão — SELLER não vê financeiro (mesmo corte das tools financeiras).
        SaudeFinanceiraResult financeiro = null;
        Long inadimplentesVencidas = null;
        if (!scope.isSellerScoped()) {
            financeiro = (SaudeFinanceiraResult) saudeFinanceiraTool.execute(scope, new SaudeFinanceiraParams(null));
            InadimplentesResult inadimplentes =
                    (InadimplentesResult) inadimplentesTool.execute(scope, new InadimplentesParams());
            inadimplentesVencidas = inadimplentes.totalVencidas();
        }

        BriefingDoDiaResult.SinistrosAbertos sinistros = countOpenSinistros(scope);

        return new BriefingDoDiaResult(
                funil,
                oportunidades.retornadas(),
                oportunidades.maisDisponiveis(),
                financeiro,
                inadimplentesVencidas,
                sinistros);
    }

    /** Contagem por estágio numa única query GROUP BY escopada (unidade ou vendedor) — nunca soma em memória. */
    private BriefingDoDiaResult.SinistrosAbertos countOpenSinistros(EffectiveScope scope) {
        List<Object[]> rows = scope.isSellerScoped()
                ? sinistroRepository.countGroupedByStatusForSellerViaContract(scope.sellerId())
                : sinistroRepository.countGroupedByStatusForUnit(scope.unitId());

        Map<SinistroStatus, Long> counts = new EnumMap<>(SinistroStatus.class);
        for (Object[] row : rows) {
            counts.put((SinistroStatus) row[0], (Long) row[1]);
        }
        return new BriefingDoDiaResult.SinistrosAbertos(
                counts.getOrDefault(SinistroStatus.ABERTO, 0L),
                counts.getOrDefault(SinistroStatus.EM_ANALISE, 0L),
                counts.getOrDefault(SinistroStatus.APROVADO, 0L));
    }
}
