package br.com.starprotecaoai.starprotecaoapi.contract.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.application.service.ContractService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.context.event.EventListener;
import org.springframework.stereotype.Component;

/**
 * Cria o contrato quando a cotação é convertida — efeito colateral movido para cá (módulo contract),
 * eliminando a dependência quotation→contract. Síncrono (mesma transação da mudança de status): se a
 * criação falhar (ex.: contrato já existe → 409), a transição inteira é revertida, mantendo a atomicidade.
 */
@Component
@RequiredArgsConstructor
public class ContractCreationListener {

    private final ContractService contractService;
    private final QuotationRepository quotationRepository;

    @EventListener
    public void onQuotationConverted(QuotationStatusChangedEvent event) {
        if (event.newStatus() != QuotationStatus.CONVERTED) {
            return;
        }
        var quotation = quotationRepository.findById(event.quotationId())
                .orElseThrow(() -> new EntityNotFoundException("Cotação não encontrada: " + event.quotationId()));
        contractService.createFromQuotation(quotation);
    }
}
