package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DateRange;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Testes da aritmética da posição financeira. Vieram do {@code FinancialEntryServiceTest}: a conta
 * mudou de módulo, então os testes atravessam o seam novo — não ficam duplicados nos dois.
 *
 * <p>O que estas asserções travam são as definições de negócio, não a implementação: CANCELADO fora
 * dos totais mas dentro do {@code count}, a receber = PENDENTE + VENCIDO, despesa só quando PAGA.
 */
@ExtendWith(MockitoExtension.class)
class FinancialPositionServiceTest {

    @Mock private FinancialEntryRepository financialEntryRepository;

    @InjectMocks private FinancialPositionService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();
    private final UUID customerId = UUID.randomUUID();

    private final DateRange janela = new DateRange(
            OffsetDateTime.now().minusDays(30), OffsetDateTime.now());

    private static FinancialAggregateRow row(FinancialEntryStatus status, FinancialDirection direction,
                                             String total, long count) {
        return new FinancialAggregateRow(status, direction, new BigDecimal(total), count);
    }

    // --- aritmética ---

    @Test
    void headlineTotalsExcludeCancelled() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of(
                row(FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "1000.00", 2),
                row(FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "200.00", 1),
                row(FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "150.00", 1),
                row(FinancialEntryStatus.PAGO, FinancialDirection.DESPESA, "300.00", 1),
                row(FinancialEntryStatus.CANCELADO, FinancialDirection.RECEITA, "999.00", 1)));

        FinancialPosition p = service.ofUnit(unidade(), janela);

        assertThat(p.totalReceitas()).isEqualByComparingTo("1000.00");
        assertThat(p.totalDespesas()).isEqualByComparingTo("300.00");
        assertThat(p.saldo()).isEqualByComparingTo("700.00");
        assertThat(p.aReceber()).isEqualByComparingTo("350.00");   // PENDENTE 200 + VENCIDO 150
        assertThat(p.vencido()).isEqualByComparingTo("150.00");
        // count conta tudo, inclusive o CANCELADO que ficou fora dos totais
        assertThat(p.count()).isEqualTo(6);
    }

    @Test
    void byStatusIncludesCancelledAndByDirectionExcludesIt() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of(
                row(FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "1000.00", 2),
                row(FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "200.00", 1),
                row(FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "150.00", 1),
                row(FinancialEntryStatus.PAGO, FinancialDirection.DESPESA, "300.00", 1),
                row(FinancialEntryStatus.CANCELADO, FinancialDirection.RECEITA, "999.00", 1)));

        FinancialPosition p = service.ofUnit(unidade(), janela);

        // byStatus: PAGO soma receita + despesa; CANCELADO aparece
        assertThat(p.byStatus().get(FinancialEntryStatus.PAGO)).isEqualByComparingTo("1300.00");
        assertThat(p.byStatus().get(FinancialEntryStatus.CANCELADO)).isEqualByComparingTo("999.00");
        // byDirection: sem o CANCELADO
        assertThat(p.byDirection().get(FinancialDirection.RECEITA)).isEqualByComparingTo("1350.00");
        assertThat(p.byDirection().get(FinancialDirection.DESPESA)).isEqualByComparingTo("300.00");
    }

    @Test
    void fillsEveryEnumKeyWithZeroWhenThereIsNothing() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of());

        FinancialPosition p = service.ofUnit(unidade(), janela);

        assertThat(p.count()).isZero();
        assertThat(p.saldo()).isEqualByComparingTo("0");
        assertThat(p.byStatus()).containsOnlyKeys(FinancialEntryStatus.values());
        assertThat(p.byStatus().values()).allSatisfy(v -> assertThat(v).isEqualByComparingTo("0"));
        assertThat(p.byDirection()).containsOnlyKeys(FinancialDirection.values());
        assertThat(p.byDirection().values()).allSatisfy(v -> assertThat(v).isEqualByComparingTo("0"));
    }

    @Test
    void unpaidExpenseDoesNotCountAsSpending() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of(
                row(FinancialEntryStatus.PENDENTE, FinancialDirection.DESPESA, "500.00", 1)));

        FinancialPosition p = service.ofUnit(unidade(), janela);

        // Despesa só entra no caixa quando PAGA; mas ela existe e aparece no breakdown por direção.
        assertThat(p.totalDespesas()).isEqualByComparingTo("0");
        assertThat(p.saldo()).isEqualByComparingTo("0");
        assertThat(p.byDirection().get(FinancialDirection.DESPESA)).isEqualByComparingTo("500.00");
    }

    // --- escolha do recorte ---

    @Test
    void unitWideUsesTheUnitQuery() {
        when(financialEntryRepository.aggregateByUnit(eq(unitId), any(), any())).thenReturn(List.of());

        service.ofUnit(unidade(), janela);

        verify(financialEntryRepository).aggregateByUnit(eq(unitId), any(), any());
        verify(financialEntryRepository, never()).aggregateByUnitAndSeller(any(), any(), any(), any());
    }

    @Test
    void sellerScopeUsesTheSellerScopedQuery() {
        when(financialEntryRepository.aggregateByUnitAndSeller(eq(unitId), eq(sellerId), any(), any()))
                .thenReturn(List.of());

        service.ofUnit(vendedor(), janela);

        verify(financialEntryRepository).aggregateByUnitAndSeller(eq(unitId), eq(sellerId), any(), any());
        verify(financialEntryRepository, never()).aggregateByUnit(any(), any(), any());
    }

    @Test
    void customerPositionUsesTheCustomerQuery() {
        when(financialEntryRepository.aggregateByCustomer(unitId, customerId)).thenReturn(List.of(
                row(FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "300.00", 3),
                row(FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "80.00", 1),
                row(FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "120.00", 1)));

        FinancialPosition p = service.ofCustomer(unidade(), customerId);

        assertThat(p.totalReceitas()).isEqualByComparingTo("300.00");
        assertThat(p.aReceber()).isEqualByComparingTo("200.00"); // 80 pendente + 120 vencido
        assertThat(p.vencido()).isEqualByComparingTo("120.00");
        verify(financialEntryRepository, never()).aggregateByCustomerAndSeller(any(), any(), any());
    }

    @Test
    void customerPositionForSellerUsesTheSellerScopedQuery() {
        when(financialEntryRepository.aggregateByCustomerAndSeller(unitId, customerId, sellerId))
                .thenReturn(List.of());

        service.ofCustomer(vendedor(), customerId);

        verify(financialEntryRepository).aggregateByCustomerAndSeller(unitId, customerId, sellerId);
        verify(financialEntryRepository, never()).aggregateByCustomer(any(), any());
    }

    private DataScope unidade() {
        return DataScope.ofUnit(tenantId, unitId);
    }

    private DataScope vendedor() {
        return DataScope.ofSeller(tenantId, unitId, sellerId);
    }
}
