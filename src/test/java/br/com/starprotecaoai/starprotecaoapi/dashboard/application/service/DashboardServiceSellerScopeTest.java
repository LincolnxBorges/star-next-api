package br.com.starprotecaoai.starprotecaoapi.dashboard.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerGoalRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * Garante que o dashboard de um SELLER é escopado ao próprio vendedor (P1: SELLER via métricas do
 * tenant inteiro e a performance de todos os vendedores). Um SELLER usa as agregações escopadas ao
 * seu sellerId; um ADMIN usa as agregações tenant-wide e não resolve vendedor.
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceSellerScopeTest {

    @Mock ContractRepository contractRepository;
    @Mock QuotationRepository quotationRepository;
    @Mock SinistroRepository sinistroRepository;
    @Mock CustomerRepository customerRepository;
    @Mock SellerRepository sellerRepository;
    @Mock SellerGoalRepository sellerGoalRepository;

    @InjectMocks DashboardService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "businessZone", "America/Sao_Paulo");
    }

    private CustomUserDetails user(String role) {
        return new CustomUserDetails(userId, "u@x.com", "hash", tenantId, role, List.of(), true, false);
    }

    @Test
    void sellerDashboardIsScopedToOwnSeller() {
        Seller seller = mock(Seller.class);
        when(seller.getId()).thenReturn(sellerId);
        when(sellerRepository.findByUserIdAndTenantId(userId, tenantId)).thenReturn(Optional.of(seller));

        service.getDashboard(tenantId, null, 7, 2026, user("SELLER"));

        // usa as agregações escopadas por vendedor
        verify(contractRepository).countBySellerIdAndStatus(sellerId, ContractStatus.ACTIVE);
        verify(quotationRepository).countDistinctCustomersBySellerId(sellerId);
        verify(sinistroRepository, atLeastOnce()).countBySellerViaContractAndStatus(eq(sellerId), any());
        verify(quotationRepository, atLeastOnce())
                .countGroupedByStatusForSellerInPeriod(eq(sellerId), any(), any());

        // nunca toca nas agregações tenant-wide
        verify(contractRepository, never()).countByTenantIdAndStatus(any(), any());
        verify(customerRepository, never()).countByTenantId(any());
        verify(quotationRepository, never()).countGroupedByStatusForTenantInPeriod(any(), any(), any());
        verify(quotationRepository, never()).countGroupedBySellerAndStatusForTenantInPeriod(any(), any(), any());
    }

    @Test
    void adminDashboardUsesTenantWideAggregates() {
        service.getDashboard(tenantId, null, 7, 2026, user("ADMIN"));

        // ADMIN não resolve vendedor
        verify(sellerRepository, never()).findByUserIdAndTenantId(any(), any());
        // usa as agregações tenant-wide, não as escopadas por vendedor
        verify(contractRepository).countByTenantIdAndStatus(tenantId, ContractStatus.ACTIVE);
        verify(quotationRepository, atLeastOnce()).countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any());
        verify(contractRepository, never()).countBySellerIdAndStatus(any(), any());
        verify(sinistroRepository, never()).countBySellerViaContractAndStatus(any(), any(SinistroStatus.class));
        verify(quotationRepository, never()).countGroupedByStatusForSellerInPeriod(any(), any(), any());
    }
}
