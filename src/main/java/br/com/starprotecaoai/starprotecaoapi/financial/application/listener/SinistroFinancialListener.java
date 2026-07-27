package br.com.starprotecaoai.starprotecaoapi.financial.application.listener;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.OffsetDateTime;

/**
 * Gera a DESPESA {@code SINISTRO_PAGO} quando um sinistro vai a PAGO — o custo do rateio que o modelo
 * mutualista precisa contabilizar. Síncrono e na MESMA transação da transição (padrão do
 * {@code ContractFinancialListener}): se o lançamento falhar, a transição de status também reverte.
 *
 * <p>É o pré-requisito do numerador da {@code indice_de_sinistralidade}: antes disso o enum
 * {@code SINISTRO_PAGO} existia mas nada o gerava.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class SinistroFinancialListener {

    private final SinistroRepository sinistroRepository;
    private final FinancialEntryRepository financialEntryRepository;

    @EventListener
    public void onSinistroPago(SinistroStatusChangedEvent event) {
        if (event.newStatus() != SinistroStatus.PAGO) {
            return; // só o pagamento gera despesa
        }

        Sinistro sinistro = sinistroRepository.findByIdAndUnitId(event.sinistroId(), event.unitId())
                .orElseThrow(() -> new EntityNotFoundException("Sinistro não encontrado para geração financeira"));

        BigDecimal amount = sinistro.getApprovedAmount();
        if (amount == null || amount.signum() <= 0) {
            // Sinistro PAGO sem valor aprovado positivo: nada a lançar (guarda defensiva).
            log.warn("Sinistro {} foi a PAGO sem approvedAmount positivo — nenhuma despesa gerada",
                    sinistro.getClaimNumber());
            return;
        }

        OffsetDateTime paidAt = sinistro.getPaidAt() != null ? sinistro.getPaidAt() : OffsetDateTime.now();

        financialEntryRepository.save(FinancialEntry.builder()
                .tenant(sinistro.getContract().getTenant())
                .unit(sinistro.getContract().getUnit())
                .contract(sinistro.getContract())
                .type(FinancialEntryType.SINISTRO_PAGO)
                .direction(FinancialDirection.DESPESA)
                .status(FinancialEntryStatus.PAGO) // o pagamento já ocorreu (transição → PAGO)
                .amount(amount)
                .dueDate(paidAt)
                .paidAt(paidAt)
                .description("Sinistro " + sinistro.getClaimNumber() + " pago")
                .build());
    }
}
