package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.QuotationFunnel;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationStatusCount;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DateRange;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * A aritmética do funil e o encadeamento de escopo — os dois pedaços que antes estavam copiados em
 * {@code DashboardService} e {@code ResumoDoFunilTool}, e que agora são testados uma vez só.
 *
 * <p>As três queries em si são exercidas contra Postgres real pelo {@code AiToolIsolationTest}, que roda
 * {@code resumo_do_funil} pelo gateway nos três escopos — inclusive provando que a projeção
 * {@code select new QuotationStatusCount(...)} casa {@code count(q)} com o {@code long} do record.
 */
@ExtendWith(MockitoExtension.class)
class QuotationFunnelServiceTest {

    @Mock QuotationRepository quotationRepository;

    @InjectMocks QuotationFunnelService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    private final DateRange janela = new DateRange(
            OffsetDateTime.parse("2026-07-01T00:00:00-03:00"),
            OffsetDateTime.parse("2026-08-01T00:00:00-03:00"));

    @Test
    void preencheTodosOsStatusComZeroEComputaAConversao() {
        when(quotationRepository.countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any()))
                .thenReturn(List.of(
                        new QuotationStatusCount(QuotationStatus.PENDING, 2L),
                        new QuotationStatusCount(QuotationStatus.CONVERTED, 3L)));

        QuotationFunnel funnel = service.inPeriod(DataScope.ofTenant(tenantId), janela);

        assertThat(funnel.total()).isEqualTo(5L);
        assertThat(funnel.conversionRate()).isEqualTo(60.0); // 3 de 5
        // Todas as chaves do enum presentes: quem monta gráfico nunca trata chave ausente.
        assertThat(funnel.byStatus()).containsOnlyKeys(QuotationStatus.values());
        assertThat(funnel.byStatus().get(QuotationStatus.APPROVED)).isZero();
        // E em ordem de declaração do enum, que é o que as duas bordas publicam como JSON.
        assertThat(funnel.byStatusNames().keySet())
                .containsExactly(QuotationStatus.PENDING.name(), QuotationStatus.APPROVED.name(),
                        QuotationStatus.REJECTED.name(), QuotationStatus.EXPIRED.name(),
                        QuotationStatus.CONVERTED.name());
    }

    @Test
    void periodoSemCotacaoNaoDividePorZero() {
        when(quotationRepository.countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any()))
                .thenReturn(List.of());

        QuotationFunnel funnel = service.inPeriod(DataScope.ofTenant(tenantId), janela);

        assertThat(funnel.total()).isZero();
        assertThat(funnel.conversionRate()).isZero();
        assertThat(funnel.byStatus()).hasSize(QuotationStatus.values().length);
    }

    @Test
    void vendedorVenceUnidadeEOperadora() {
        when(quotationRepository.countGroupedByStatusForSellerInPeriod(eq(sellerId), any(), any()))
                .thenReturn(List.of());

        service.inPeriod(DataScope.ofSeller(tenantId, unitId, sellerId), janela);

        verify(quotationRepository).countGroupedByStatusForSellerInPeriod(eq(sellerId), any(), any());
        verify(quotationRepository, never()).countGroupedByStatusForUnitInPeriod(any(), any(), any());
        verify(quotationRepository, never()).countGroupedByStatusForTenantInPeriod(any(), any(), any());
    }

    @Test
    void unidadeVenceOperadoraQuandoNaoHaVendedor() {
        when(quotationRepository.countGroupedByStatusForUnitInPeriod(eq(unitId), any(), any()))
                .thenReturn(List.of());

        service.inPeriod(DataScope.ofUnit(tenantId, unitId), janela);

        verify(quotationRepository).countGroupedByStatusForUnitInPeriod(eq(unitId), any(), any());
        verify(quotationRepository, never()).countGroupedByStatusForTenantInPeriod(any(), any(), any());
    }

    @Test
    void semUnidadeAgregaAOperadoraInteira() {
        when(quotationRepository.countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any()))
                .thenReturn(List.of());

        service.inPeriod(DataScope.ofTenant(tenantId), janela);

        verify(quotationRepository).countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any());
        verify(quotationRepository, never()).countGroupedByStatusForUnitInPeriod(any(), any(), any());
    }

    /** Sem escopo não existe "consulta sem recorte": é bug de chamador, e falha alto em vez de agregar tudo. */
    @Test
    void recusaChamadaSemEscopoOuSemJanela() {
        assertThatThrownBy(() -> service.inPeriod(null, janela))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("scope");

        assertThatThrownBy(() -> service.inPeriod(DataScope.ofUnit(tenantId, unitId), null))
                .isInstanceOf(NullPointerException.class)
                .hasMessageContaining("janela");
    }

    @Test
    void aJanelaChegaIntactaNaQuery() {
        when(quotationRepository.countGroupedByStatusForUnitInPeriod(eq(unitId), any(), any()))
                .thenReturn(List.of());

        service.inPeriod(DataScope.ofUnit(tenantId, unitId), janela);

        verify(quotationRepository).countGroupedByStatusForUnitInPeriod(
                eq(unitId), eq(janela.start()), eq(janela.end()));
    }
}
