package br.com.starprotecaoai.starprotecaoapi.financial.application.listener;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class ContractFinancialListenerTest {

    @Mock private ContractRepository contractRepository;
    @Mock private FinancialEntryRepository financialEntryRepository;

    @InjectMocks private ContractFinancialListener listener;

    private final UUID contractId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();

    private Contract contractWith(BigDecimal monthlyFee, BigDecimal adhesionFeeDiscounted, OffsetDateTime startedAt) {
        Quotation quotation = mock(Quotation.class);
        when(quotation.getMonthlyFee()).thenReturn(monthlyFee);
        when(quotation.getAdhesionFeeDiscounted()).thenReturn(adhesionFeeDiscounted);
        return Contract.builder()
                .tenant(mock(Tenant.class))
                .unit(mock(Unit.class))
                .quotation(quotation)
                .contractNumber("2026-0001")
                .startedAt(startedAt)
                .build();
    }

    /**
     * O evento ganhou dados materializados na v2 do módulo de notificação (contractNumber, contato do
     * associado, placa, mensalidade) para servir ao listener assíncrono de boas-vindas. Este listener
     * continua usando <b>só</b> contractId e unitId — adicionar componentes a um record é aditivo para
     * quem já o lê, e é por isso que enriquecer foi preferido a criar um segundo evento.
     */
    private ContractCreatedEvent contractCreatedEvent() {
        return new ContractCreatedEvent(contractId, tenantId, unitId, "2026-0001",
                UUID.randomUUID(), "Maria Cliente", "maria@example.com", "11999998888",
                "ABC1D23", new BigDecimal("189.90"), OffsetDateTime.now());
    }

    @Test
    void generatesAdesaoAndFirstMensalidadeFromQuotationValues() {
        OffsetDateTime startedAt = OffsetDateTime.now();
        Contract contract = contractWith(new BigDecimal("189.90"), new BigDecimal("272.00"), startedAt);
        when(contractRepository.findByIdAndUnitId(contractId, unitId)).thenReturn(Optional.of(contract));

        listener.onContractCreated(contractCreatedEvent());

        ArgumentCaptor<FinancialEntry> captor = ArgumentCaptor.forClass(FinancialEntry.class);
        verify(financialEntryRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        List<FinancialEntry> saved = captor.getAllValues();

        FinancialEntry adesao = saved.stream()
                .filter(e -> e.getType() == FinancialEntryType.ADESAO).findFirst().orElseThrow();
        assertThat(adesao.getDirection()).isEqualTo(FinancialDirection.RECEITA);
        assertThat(adesao.getStatus()).isEqualTo(FinancialEntryStatus.PENDENTE);
        assertThat(adesao.getAmount()).isEqualByComparingTo("272.00");   // adhesionFeeDiscounted
        assertThat(adesao.getDueDate()).isEqualTo(startedAt);
        assertThat(adesao.getContract()).isSameAs(contract);

        FinancialEntry mensalidade = saved.stream()
                .filter(e -> e.getType() == FinancialEntryType.MENSALIDADE).findFirst().orElseThrow();
        assertThat(mensalidade.getDirection()).isEqualTo(FinancialDirection.RECEITA);
        assertThat(mensalidade.getStatus()).isEqualTo(FinancialEntryStatus.PENDENTE);
        assertThat(mensalidade.getAmount()).isEqualByComparingTo("189.90"); // monthlyFee
        assertThat(mensalidade.getDueDate()).isEqualTo(startedAt.plusMonths(1));
        assertThat(mensalidade.getContract()).isSameAs(contract);
    }

    /** Regra sem adesão: não há o que receber na entrada — só a 1ª mensalidade é lançada. */
    @Test
    void quotationWithoutAdhesionGeneratesOnlyTheFirstMensalidade() {
        Contract contract = contractWith(new BigDecimal("189.90"), null, OffsetDateTime.now());
        when(contractRepository.findByIdAndUnitId(contractId, unitId)).thenReturn(Optional.of(contract));

        listener.onContractCreated(contractCreatedEvent());

        ArgumentCaptor<FinancialEntry> captor = ArgumentCaptor.forClass(FinancialEntry.class);
        verify(financialEntryRepository).save(captor.capture());
        assertThat(captor.getValue().getType()).isEqualTo(FinancialEntryType.MENSALIDADE);
    }

    /** Desconto 100% zera a adesão, mas ela existe: o lançamento de R$ 0,00 é gerado (D5 de 2026-10-05). */
    @Test
    void fullDiscountStillGeneratesAZeroAdesao() {
        Contract contract = contractWith(new BigDecimal("189.90"), new BigDecimal("0.00"), OffsetDateTime.now());
        when(contractRepository.findByIdAndUnitId(contractId, unitId)).thenReturn(Optional.of(contract));

        listener.onContractCreated(contractCreatedEvent());

        ArgumentCaptor<FinancialEntry> captor = ArgumentCaptor.forClass(FinancialEntry.class);
        verify(financialEntryRepository, org.mockito.Mockito.times(2)).save(captor.capture());
        assertThat(captor.getAllValues())
                .anySatisfy(e -> {
                    assertThat(e.getType()).isEqualTo(FinancialEntryType.ADESAO);
                    assertThat(e.getAmount()).isEqualByComparingTo("0.00");
                });
    }

    @Test
    void throwsWhenContractNotFound() {
        when(contractRepository.findByIdAndUnitId(contractId, unitId)).thenReturn(Optional.empty());

        assertThatThrownBy(() -> listener.onContractCreated(contractCreatedEvent()))
                .isInstanceOf(EntityNotFoundException.class);

        verify(financialEntryRepository, org.mockito.Mockito.never()).save(org.mockito.ArgumentMatchers.any());
    }
}
