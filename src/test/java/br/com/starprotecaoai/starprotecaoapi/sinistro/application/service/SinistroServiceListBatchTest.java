package br.com.starprotecaoai.starprotecaoapi.sinistro.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.SinistroResponse;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.SinistroDocument;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroDocumentRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Garante que a listagem de sinistros busca os documentos de toda a página em UMA query
 * (findAllBySinistroIdIn), em vez de 1 query por sinistro (N+1). Cada resposta recebe só os
 * seus próprios documentos.
 */
@ExtendWith(MockitoExtension.class)
class SinistroServiceListBatchTest {

    private final SinistroRepository sinistroRepository = mock(SinistroRepository.class);
    private final SinistroDocumentRepository sinistroDocumentRepository = mock(SinistroDocumentRepository.class);

    private final SinistroService service = new SinistroService(
            sinistroRepository,
            mock(NumberSequenceRepository.class),
            sinistroDocumentRepository,
            mock(ContractRepository.class),
            mock(SellerRepository.class),
            Optional.empty(),
            mock(ApplicationEventPublisher.class));

    private final UUID unitId = UUID.randomUUID();

    private CustomUserDetails admin() {
        return new CustomUserDetails(UUID.randomUUID(), "a@x.com", "hash", UUID.randomUUID(),
                "ADMIN", List.of(), true, false);
    }

    private Sinistro mockSinistro(UUID id) {
        Sinistro s = mock(Sinistro.class);
        when(s.getId()).thenReturn(id);
        when(s.getContract()).thenReturn(mock(Contract.class));
        when(s.getCustomer()).thenReturn(mock(Customer.class));
        when(s.getVehicle()).thenReturn(mock(Vehicle.class));
        return s;
    }

    private SinistroDocument docFor(UUID sinistroId) {
        SinistroDocument d = mock(SinistroDocument.class);
        Sinistro back = mock(Sinistro.class);
        when(back.getId()).thenReturn(sinistroId);
        when(d.getSinistro()).thenReturn(back);
        return d;
    }

    @Test
    void documentsAreFetchedInASingleBatchQuery() {
        UUID id1 = UUID.randomUUID();
        UUID id2 = UUID.randomUUID();
        // Constrói os mocks (que fazem stubbing internamente) ANTES de iniciar os when() abaixo,
        // para não aninhar stubbing (UnfinishedStubbingException).
        Sinistro s1 = mockSinistro(id1);
        Sinistro s2 = mockSinistro(id2);
        Page<Sinistro> page = new PageImpl<>(List.of(s1, s2));
        SinistroDocument doc1 = docFor(id1); // só o sinistro id1 tem documento

        when(sinistroRepository.findAll(any(Specification.class), any(Pageable.class))).thenReturn(page);
        when(sinistroDocumentRepository.findAllBySinistroIdIn(any())).thenReturn(List.of(doc1));

        Page<SinistroResponse> result = service.list(unitId, null, null, null, admin(), Pageable.unpaged());

        // Uma única query em lote; nunca a versão por-sinistro.
        verify(sinistroDocumentRepository, times(1)).findAllBySinistroIdIn(any());
        verify(sinistroDocumentRepository, never()).findAllBySinistroId(any());

        // Cada sinistro recebe só os seus documentos.
        List<SinistroResponse> content = result.getContent();
        assertEquals(2, content.size());
        assertEquals(1, content.get(0).documents().size()); // id1
        assertEquals(0, content.get(1).documents().size()); // id2
    }
}
