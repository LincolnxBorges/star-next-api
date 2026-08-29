package br.com.starprotecaoai.starprotecaoapi.financial.application.listener;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * O SINISTRO_PAGO (numerador da sinistralidade) passa a existir: sinistro → PAGO gera a despesa financeira,
 * na mesma transação. Só o PAGO gera; sem valor aprovado positivo, nada é lançado.
 */
@ExtendWith(MockitoExtension.class)
class SinistroFinancialListenerTest {

    @Mock SinistroRepository sinistroRepository;
    @Mock FinancialEntryRepository financialEntryRepository;

    @InjectMocks SinistroFinancialListener listener;

    private static final UUID SINISTRO_ID = UUID.randomUUID();
    private static final UUID UNIT_ID = UUID.randomUUID();

    private SinistroStatusChangedEvent event(SinistroStatus newStatus) {
        return new SinistroStatusChangedEvent(SINISTRO_ID, "SIN-2026-0001", UUID.randomUUID(),
                "Cliente", "c@x.com", "5511999", SinistroStatus.APROVADO, newStatus,
                UUID.randomUUID(), UNIT_ID,
                // Campos materializados que a v2 do módulo de notificação acrescentou para o e-mail ao
                // associado. Este listener é síncrono e usa só sinistroId/unitId/status.
                SinistroType.COLISAO, OffsetDateTime.now().minusDays(2), "Toyota Corolla 2020",
                "ABC1D23", new BigDecimal("18000.00"), null, null);
    }

    @Test
    void pagoGeraDespesaSinistroPago() {
        Sinistro sinistro = mockSinistro(new BigDecimal("5000.00"));
        when(sinistroRepository.findByIdAndUnitId(SINISTRO_ID, UNIT_ID)).thenReturn(Optional.of(sinistro));

        listener.onSinistroPago(event(SinistroStatus.PAGO));

        ArgumentCaptor<FinancialEntry> captor = ArgumentCaptor.forClass(FinancialEntry.class);
        verify(financialEntryRepository).save(captor.capture());
        FinancialEntry entry = captor.getValue();
        assertThat(entry.getType()).isEqualTo(FinancialEntryType.SINISTRO_PAGO);
        assertThat(entry.getDirection()).isEqualTo(FinancialDirection.DESPESA);
        assertThat(entry.getStatus()).isEqualTo(FinancialEntryStatus.PAGO);
        assertThat(entry.getAmount()).isEqualByComparingTo("5000.00");
        assertThat(entry.getPaidAt()).isNotNull();
    }

    @Test
    void naoPagoNaoGeraNada() {
        listener.onSinistroPago(event(SinistroStatus.APROVADO));
        verifyNoInteractions(sinistroRepository, financialEntryRepository);
    }

    @Test
    void pagoSemValorAprovadoNaoGera() {
        Sinistro sinistro = mockSinistro(null);
        when(sinistroRepository.findByIdAndUnitId(SINISTRO_ID, UNIT_ID)).thenReturn(Optional.of(sinistro));

        listener.onSinistroPago(event(SinistroStatus.PAGO));

        verify(financialEntryRepository, never()).save(any());
    }

    private Sinistro mockSinistro(BigDecimal approvedAmount) {
        Sinistro sinistro = org.mockito.Mockito.mock(Sinistro.class);
        when(sinistro.getApprovedAmount()).thenReturn(approvedAmount);
        when(sinistro.getClaimNumber()).thenReturn("SIN-2026-0001");
        if (approvedAmount != null && approvedAmount.signum() > 0) {
            Contract contract = org.mockito.Mockito.mock(Contract.class);
            when(contract.getTenant()).thenReturn(new Tenant());
            when(contract.getUnit()).thenReturn(new Unit());
            when(sinistro.getContract()).thenReturn(contract);
            when(sinistro.getPaidAt()).thenReturn(null);
        }
        return sinistro;
    }
}
