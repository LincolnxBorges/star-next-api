package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.AiPeriod;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Parse tolerante do {@link AiPeriod} (o smoke real mostrou o modelo mandando variações). Em especial: "mes"
 * com borda de palavra — NÃO pode casar dentro de "trimestre"/"semestre".
 */
class AiPeriodTest {

    @Test
    void reconheceVariacoesDeMes() {
        assertThat(AiPeriod.parse("mes", AiPeriod.SEMANA)).isEqualTo(AiPeriod.MES);
        assertThat(AiPeriod.parse("mês", AiPeriod.SEMANA)).isEqualTo(AiPeriod.MES);       // acento
        assertThat(AiPeriod.parse("este mês", AiPeriod.SEMANA)).isEqualTo(AiPeriod.MES);
        assertThat(AiPeriod.parse("mensal", AiPeriod.SEMANA)).isEqualTo(AiPeriod.MES);
        assertThat(AiPeriod.parse("month", AiPeriod.SEMANA)).isEqualTo(AiPeriod.MES);
    }

    @Test
    void naoCasaMesDentroDeOutraPalavra() {
        assertThat(AiPeriod.parse("trimestre", AiPeriod.SEMANA)).isEqualTo(AiPeriod.SEMANA);
        assertThat(AiPeriod.parse("semestre", AiPeriod.SEMANA)).isEqualTo(AiPeriod.SEMANA);
    }

    @Test
    void hojeSemanaEFallback() {
        assertThat(AiPeriod.parse("hoje", AiPeriod.SEMANA)).isEqualTo(AiPeriod.HOJE);
        assertThat(AiPeriod.parse("semana", AiPeriod.MES)).isEqualTo(AiPeriod.SEMANA);
        assertThat(AiPeriod.parse(null, AiPeriod.MES)).isEqualTo(AiPeriod.MES);           // default
        assertThat(AiPeriod.parse("xpto", AiPeriod.MES)).isEqualTo(AiPeriod.MES);         // desconhecido → fallback
    }
}
