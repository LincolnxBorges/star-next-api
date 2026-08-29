package br.com.starprotecaoai.starprotecaoapi.contract.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.application.service.ContractService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.Mockito.*;

/**
 * A criação do contrato virou efeito colateral do QuotationStatusChangedEvent (desacopla quotation→contract):
 * dispara só no CONVERTED, ignora os demais status.
 */
@ExtendWith(MockitoExtension.class)
class ContractCreationListenerTest {

    @Mock ContractService contractService;
    @Mock QuotationRepository quotationRepository;

    @InjectMocks ContractCreationListener listener;

    private QuotationStatusChangedEvent event(UUID quotationId, QuotationStatus newStatus) {
        return new QuotationStatusChangedEvent(quotationId, "ABC1D23",
                UUID.randomUUID(), "Cliente", "c@x.com", "5511999",
                QuotationStatus.APPROVED, newStatus, UUID.randomUUID(), UUID.randomUUID(),
                // Campos materializados que a v2 do módulo de notificação acrescentou para o e-mail
                // ao associado. Este listener é síncrono e usa só quotationId/status — enriquecer um
                // record é aditivo para quem já o lê.
                "Honda Civic 2021", new BigDecimal("189.90"), new BigDecimal("612.50"),
                new BigDecimal("490.00"), new BigDecimal("250.00"),
                OffsetDateTime.now().plusDays(7), "João Vendedor");
    }

    @Test
    void convertedCreatesContract() {
        UUID quotationId = UUID.randomUUID();
        Quotation quotation = mock(Quotation.class);
        when(quotationRepository.findById(quotationId)).thenReturn(Optional.of(quotation));

        listener.onQuotationConverted(event(quotationId, QuotationStatus.CONVERTED));

        verify(contractService).createFromQuotation(quotation);
    }

    @Test
    void nonConvertedIsIgnored() {
        listener.onQuotationConverted(event(UUID.randomUUID(), QuotationStatus.REJECTED));

        verifyNoInteractions(quotationRepository, contractService);
    }
}
