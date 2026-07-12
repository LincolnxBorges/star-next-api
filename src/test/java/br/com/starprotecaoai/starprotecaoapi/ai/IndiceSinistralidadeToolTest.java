package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.IndiceSinistralidadeParams;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.IndiceSinistralidadeResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.IndiceSinistralidadeTool;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.when;

/**
 * Aritmética do índice de sinistralidade (numerador/denominador escopados por unidade, vindos das duas
 * queries reais; aqui mockadas). Divisão por zero (sem receita contratada) → 0.
 */
@ExtendWith(MockitoExtension.class)
class IndiceSinistralidadeToolTest {

    @Mock SinistroRepository sinistroRepository;
    @Mock ContractRepository contractRepository;

    private static final UUID UNIT = UUID.randomUUID();

    private IndiceSinistralidadeTool tool() {
        IndiceSinistralidadeTool tool = new IndiceSinistralidadeTool(sinistroRepository, contractRepository);
        ReflectionTestUtils.setField(tool, "businessZone", "America/Sao_Paulo");
        return tool;
    }

    private EffectiveScope unitScope() {
        return new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
    }

    @Test
    void calculaIndicePercentual() {
        when(sinistroRepository.sumApprovedAmountPaidForUnitInPeriod(eq(UNIT), any(), any()))
                .thenReturn(new BigDecimal("41000"));
        when(contractRepository.sumContractedMonthlyRevenueForUnit(UNIT))
                .thenReturn(new BigDecimal("108000"));

        IndiceSinistralidadeResult r = (IndiceSinistralidadeResult)
                tool().execute(unitScope(), new IndiceSinistralidadeParams("mes"));

        assertThat(r.sinistrosPagos()).isEqualByComparingTo("41000");
        assertThat(r.receitaContratada()).isEqualByComparingTo("108000");
        assertThat(r.indicePercentual()).isEqualByComparingTo("37.96"); // 41000*100/108000
    }

    @Test
    void semReceitaContratadaIndiceZero() {
        when(sinistroRepository.sumApprovedAmountPaidForUnitInPeriod(eq(UNIT), any(), any()))
                .thenReturn(new BigDecimal("5000"));
        when(contractRepository.sumContractedMonthlyRevenueForUnit(UNIT)).thenReturn(BigDecimal.ZERO);

        IndiceSinistralidadeResult r = (IndiceSinistralidadeResult)
                tool().execute(unitScope(), new IndiceSinistralidadeParams(null));

        assertThat(r.indicePercentual()).isEqualByComparingTo("0"); // sem divisão por zero
    }
}
