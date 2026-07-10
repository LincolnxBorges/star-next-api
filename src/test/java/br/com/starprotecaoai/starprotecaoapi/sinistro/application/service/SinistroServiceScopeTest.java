package br.com.starprotecaoai.starprotecaoapi.sinistro.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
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
                sellerRepository,
                Optional.empty(),
                mock(ApplicationEventPublisher.class));
    }

    private CustomUserDetails user(String role) {
        return new CustomUserDetails(userId, "u@x.com", "hash", tenantId, role, List.of(unitId), true, false);
    }

    private void stubSellerAndEmptyScope() {
        Seller seller = mock(Seller.class);
        when(seller.getId()).thenReturn(UUID.randomUUID());
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));
        when(sinistroRepository.findOne(any(Specification.class))).thenReturn(Optional.empty());
    }

    @Test
    void sellerCannotDownloadOthersDocument() {
        stubSellerAndEmptyScope();

        assertThatThrownBy(() -> service.downloadDocument(unitId, sinistroId, docId, user("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

        verify(sellerRepository).findByUserIdAndTenantId(userId, tenantId);
        // documento nunca é carregado — barrado já no sinistro pai
        verify(sinistroDocumentRepository, never()).findByIdAndSinistroId(any(), any());
    }

    @Test
    void sellerCannotReadOthersDocumentMetadata() {
        stubSellerAndEmptyScope();

        assertThatThrownBy(() -> service.findDocumentOrThrow(unitId, sinistroId, docId, user("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

        verify(sellerRepository).findByUserIdAndTenantId(userId, tenantId);
        verify(sinistroDocumentRepository, never()).findByIdAndSinistroId(any(), any());
    }

    @Test
    void sellerCannotAttachToOthersSinistro() {
        stubSellerAndEmptyScope();

        assertThatThrownBy(() -> service.addDocument(unitId, sinistroId, null, "desc", user("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

        verify(sellerRepository).findByUserIdAndTenantId(userId, tenantId);
    }

    @Test
    void adminDownloadIsNotScopedBySeller() {
        when(sinistroRepository.findOne(any(Specification.class))).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.downloadDocument(unitId, sinistroId, docId, user("ADMIN")))
                .isInstanceOf(EntityNotFoundException.class);

        verify(sellerRepository, never()).findByUserIdAndTenantId(any(), any());
    }
}
