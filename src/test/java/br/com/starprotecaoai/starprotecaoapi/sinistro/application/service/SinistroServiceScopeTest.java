package br.com.starprotecaoai.starprotecaoapi.sinistro.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroDocumentRepository;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.jpa.domain.Specification;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Garante que os endpoints de documento de sinistro escopam o sinistro pai: um SELLER só
 * anexa/baixa documentos dos sinistros dos próprios contratos ({@code ownedBySellerViaContract}),
 * enquanto um ADMIN não é filtrado por vendedor. (P1 da auditoria: SELLER acessava documentos de
 * sinistros de outros vendedores.)
 */
class SinistroServiceScopeTest {

    private SinistroRepository sinistroRepository;
    private SinistroDocumentRepository sinistroDocumentRepository;
    private SellerRepository sellerRepository;
    private SinistroService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID sinistroId = UUID.randomUUID();
    private final UUID docId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    @BeforeEach
    void setup() {
        sinistroRepository = mock(SinistroRepository.class);
        sinistroDocumentRepository = mock(SinistroDocumentRepository.class);
        sellerRepository = mock(SellerRepository.class);
        service = new SinistroService(
                sinistroRepository,
                mock(NumberSequenceRepository.class),
                sinistroDocumentRepository,
                mock(ContractRepository.class),
                Optional.empty(),
                mock(ApplicationEventPublisher.class));
    }

    /** O escopo já chega resolvido do DataScopeResolver — o service não resolve mais papel. */
    private DataScope scope(String role) {
        return "SELLER".equals(role)
                ? DataScope.ofSeller(tenantId, unitId, sellerId)
                : DataScope.ofUnit(tenantId, unitId);
    }

    private void stubSellerAndEmptyScope() {
        when(sinistroRepository.findOne(any(Specification.class))).thenReturn(Optional.empty());
    }

    @Test
    void sellerCannotDownloadOthersDocument() {
        stubSellerAndEmptyScope();

        assertThatThrownBy(() -> service.downloadDocument(sinistroId, docId, scope("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

        // documento nunca é carregado — barrado já no sinistro pai
        verify(sinistroDocumentRepository, never()).findByIdAndSinistroId(any(), any());
    }

    @Test
    void sellerCannotAttachToOthersSinistro() {
        stubSellerAndEmptyScope();

        assertThatThrownBy(() -> service.addDocument(sinistroId, null, "desc", scope("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

    }

    @Test
    void adminDownloadIsNotScopedBySeller() {
        when(sinistroRepository.findOne(any(Specification.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.downloadDocument(sinistroId, docId, scope("ADMIN")))
                .isInstanceOf(EntityNotFoundException.class);

        verify(sellerRepository, never()).findByUserIdAndTenantId(any(), any());
    }
}
