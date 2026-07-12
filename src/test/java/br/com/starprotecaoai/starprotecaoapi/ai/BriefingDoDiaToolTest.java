package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.BriefingDoDiaParams;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.BriefingDoDiaResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.BriefingDoDiaTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.FunnelResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.InadimplentesResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.InadimplentesTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.OportunidadesResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.OportunidadesTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.ResumoDoFunilTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.SaudeFinanceiraResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.SaudeFinanceiraTool;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.when;

/**
 * Composição do {@code briefing_do_dia}: reúne os blocos das tools irmãs numa resposta, respeitando o papel —
 * gestão vê financeiro/inadimplência; SELLER recebe briefing reduzido (financeiro null) e sinistros escopados
 * ao próprio vendedor. Contagem de sinistros vem de uma query GROUP BY escopada.
 */
@ExtendWith(MockitoExtension.class)
class BriefingDoDiaToolTest {

    @Mock ResumoDoFunilTool funilTool;
    @Mock OportunidadesTool oportunidadesTool;
    @Mock SaudeFinanceiraTool saudeFinanceiraTool;
    @Mock InadimplentesTool inadimplentesTool;
    @Mock SinistroRepository sinistroRepository;

    @InjectMocks BriefingDoDiaTool tool;

    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID SELLER = UUID.randomUUID();

    private void stubLeituraBase() {
        when(funilTool.execute(any(), any()))
                .thenReturn(new FunnelResult("semana", 10, Map.of("PENDING", 5L, "CONVERTED", 2L), 20.0));
        when(oportunidadesTool.execute(any(), any()))
                .thenReturn(new OportunidadesResult(3, true, List.of()));
    }

    private List<Object[]> sinistrosRows() {
        return List.of(
                new Object[]{SinistroStatus.ABERTO, 2L},
                new Object[]{SinistroStatus.EM_ANALISE, 1L},
                new Object[]{SinistroStatus.APROVADO, 3L});
    }

    @Test
    void gestaoRecebeBriefingCompleto() {
        stubLeituraBase();
        when(saudeFinanceiraTool.execute(any(), any())).thenReturn(new SaudeFinanceiraResult(
                "mes", new BigDecimal("108000"), new BigDecimal("41000"), new BigDecimal("67000"),
                new BigDecimal("12000"), new BigDecimal("3200")));
        when(inadimplentesTool.execute(any(), any())).thenReturn(new InadimplentesResult(4, List.of()));
        when(sinistroRepository.countGroupedByStatusForUnit(UNIT)).thenReturn(sinistrosRows());

        EffectiveScope gestao = new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
        BriefingDoDiaResult r = (BriefingDoDiaResult) tool.execute(gestao, new BriefingDoDiaParams());

        assertThat(r.funil().total()).isEqualTo(10);
        assertThat(r.oportunidades()).isEqualTo(3);
        assertThat(r.oportunidadesHaMais()).isTrue();
        assertThat(r.financeiro()).isNotNull();
        assertThat(r.financeiro().vencido()).isEqualByComparingTo("3200");
        assertThat(r.inadimplentesVencidas()).isEqualTo(4L);
        assertThat(r.sinistros().abertos()).isEqualTo(2L);
        assertThat(r.sinistros().emAnalise()).isEqualTo(1L);
        assertThat(r.sinistros().aguardandoPagamento()).isEqualTo(3L);
    }

    @Test
    void sellerRecebeBriefingSemFinanceiro() {
        stubLeituraBase();
        when(sinistroRepository.countGroupedByStatusForSellerViaContract(SELLER)).thenReturn(List.of());

        EffectiveScope seller = new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, SELLER);
        BriefingDoDiaResult r = (BriefingDoDiaResult) tool.execute(seller, new BriefingDoDiaParams());

        assertThat(r.financeiro()).isNull();
        assertThat(r.inadimplentesVencidas()).isNull();
        assertThat(r.oportunidades()).isEqualTo(3);
        // sem sinistros retornados pela query escopada → zeros preenchidos
        assertThat(r.sinistros().abertos()).isZero();
        assertThat(r.sinistros().aguardandoPagamento()).isZero();
    }
}
