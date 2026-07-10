package br.com.starprotecaoai.starprotecaoapi.sinistro.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroDocumentRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Guarda de status no deleteDocument: não se pode excluir documentos (evidências) de um sinistro já
 * encerrado (PAGO/NEGADO) — mesma guarda do addDocument.
 */
class SinistroServiceDeleteDocumentTest {

    private SinistroRepository sinistroRepository;
    private SinistroDocumentRepository sinistroDocumentRepository;
    private SinistroService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID sinistroId = UUID.randomUUID();
    private final UUID docId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        sinistroRepository = mock(SinistroRepository.class);
        sinistroDocumentRepository = mock(SinistroDocumentRepository.class);
        service = new SinistroService(
                sinistroRepository,
                mock(NumberSequenceRepository.class),
                sinistroDocumentRepository,
                mock(ContractRepository.class),
                mock(SellerRepository.class),
                Optional.empty(),
                mock(ApplicationEventPublisher.class));
    }

    @Test
    void cannotDeleteDocumentOfClosedSinistro() {
        Sinistro pago = mock(Sinistro.class);
        when(pago.getStatus()).thenReturn(SinistroStatus.PAGO);
        when(sinistroRepository.findByIdAndUnitId(sinistroId, unitId)).thenReturn(Optional.of(pago));

        assertThatThrownBy(() -> service.deleteDocument(unitId, sinistroId, docId))
                .isInstanceOf(IllegalArgumentException.class);

        // barrado antes de tocar no documento/storage
        verify(sinistroDocumentRepository, never()).findByIdAndSinistroId(any(), any());
        verify(sinistroDocumentRepository, never()).delete(any());
    }
}
