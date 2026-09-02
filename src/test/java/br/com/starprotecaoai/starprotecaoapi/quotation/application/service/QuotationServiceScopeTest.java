package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.application.service.ContractService;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerInteractionService;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerService;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateQuotationStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerUnitAssignmentRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleService;
import jakarta.persistence.EntityNotFoundException;
import org.springframework.data.jpa.domain.Specification;

import java.time.OffsetDateTime;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.context.ApplicationEventPublisher;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;

/**
 * Garante que {@code updateStatus} escopa o carregamento da cotação: um SELLER só pode
 * aprovar/rejeitar/converter as próprias cotações (passa por {@code ownedBySeller}), enquanto
 * um ADMIN não é filtrado por vendedor. (P1 da auditoria: SELLER mudava status de qualquer cotação.)
 */
@ExtendWith(MockitoExtension.class)
class QuotationServiceScopeTest {

    @Mock QuotationRepository quotationRepository;
    @Mock CustomerService customerService;
    @Mock CustomerRepository customerRepository;
    @Mock VehicleService vehicleService;
    @Mock RoundRobinService roundRobinService;
    @Mock CustomerInteractionService interactionService;
    @Mock SellerRepository sellerRepository;
    @Mock SellerUnitAssignmentRepository sellerUnitAssignmentRepository;
    @Mock TenantRepository tenantRepository;
    @Mock UnitRepository unitRepository;
    @Mock ContractService contractService;
    @Mock ApplicationEventPublisher eventPublisher;

    @InjectMocks QuotationService service;

    private final UUID unitId = UUID.randomUUID();
    private final UUID quotationId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID tenantId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    /** O escopo já chega resolvido do DataScopeResolver — o service não resolve mais papel. */
    private DataScope scope(String role) {
        return "SELLER".equals(role)
                ? DataScope.ofSeller(tenantId, unitId, sellerId)
                : DataScope.ofUnit(tenantId, unitId);
    }

    @Test
    void sellerCannotUpdateAnotherSellersQuotation() {
        // findOne com o spec escopado (inUnit + hasId + ownedBySeller) não acha nada
        when(quotationRepository.findOne(any(Specification.class)))
                .thenReturn(Optional.empty());

        var req = new UpdateQuotationStatusRequest(QuotationStatus.APPROVED, null);

        assertThatThrownBy(() -> service.updateStatus(quotationId, req, scope("SELLER")))
                .isInstanceOf(EntityNotFoundException.class);

        // Resolver o vendedor deixou de ser trabalho do service (é do DataScopeResolver); o que este
        // teste ainda prova é que a carga passa pelo spec escopado, e nunca por um finder sem vendedor.
        verify(quotationRepository).findOne(any(Specification.class));
        verify(quotationRepository, never()).findByIdAndUnitId(any(), any());
    }

    @Test
    void adminIsNotScopedBySeller() {
        when(quotationRepository.findOne(any(Specification.class)))
                .thenReturn(Optional.empty());

        var req = new UpdateQuotationStatusRequest(QuotationStatus.APPROVED, null);

        assertThatThrownBy(() -> service.updateStatus(quotationId, req, scope("ADMIN")))
                .isInstanceOf(EntityNotFoundException.class);

        // ADMIN não resolve vendedor — não passa por ownedBySeller
        verify(sellerRepository, never()).findByUserIdAndTenantId(any(), any());
    }

    @Test
    void expiredQuotationCannotBeApproved() {
        Quotation expired = mock(Quotation.class);
        when(expired.getExpiresAt()).thenReturn(OffsetDateTime.now().minusDays(1));
        when(quotationRepository.findOne(any(Specification.class))).thenReturn(Optional.of(expired));

        var req = new UpdateQuotationStatusRequest(QuotationStatus.APPROVED, null);

        assertThatThrownBy(() -> service.updateStatus(quotationId, req, scope("ADMIN")))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("expirada");

        // não persiste a transição de uma cotação vencida
        verify(quotationRepository, never()).save(any());
    }
}
