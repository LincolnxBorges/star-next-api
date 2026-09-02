package br.com.starprotecaoai.starprotecaoapi.dashboard.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationFunnelService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.QuotationFunnel;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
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
    @Mock QuotationFunnelService quotationFunnelService;

    @InjectMocks DashboardService service;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID userId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        ReflectionTestUtils.setField(service, "businessZone", "America/Sao_Paulo");
        lenient().when(quotationFunnelService.inPeriod(any(), any(), any(), any()))
                .thenReturn(new QuotationFunnel(0L, new java.util.EnumMap<>(QuotationStatus.class), 0.0));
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
        // O dashboard responde por PASSAR o vendedor; escolher a query é do QuotationFunnelService.
        verify(quotationFunnelService).inPeriod(eq(tenantId), eq(null), eq(sellerId), any());

        // nunca toca nas agregações tenant-wide
        verify(contractRepository, never()).countByTenantIdAndStatus(any(), any());
        verify(customerRepository, never()).countByTenantId(any());
        verify(quotationRepository, never()).countGroupedBySellerAndStatusForTenantInPeriod(any(), any(), any());
    }

    @Test
    void adminDashboardUsesTenantWideAggregates() {
        service.getDashboard(tenantId, null, 7, 2026, user("ADMIN"));

        // ADMIN não resolve vendedor
        verify(sellerRepository, never()).findByUserIdAndTenantId(any(), any());
        // usa as agregações tenant-wide, não as escopadas por vendedor
        verify(contractRepository).countByTenantIdAndStatus(tenantId, ContractStatus.ACTIVE);
        // Sem vendedor e sem unidade: o funil pedido é o da operadora inteira.
        verify(quotationFunnelService).inPeriod(eq(tenantId), eq(null), eq(null), any());
        verify(contractRepository, never()).countBySellerIdAndStatus(any(), any());
        verify(sinistroRepository, never()).countBySellerViaContractAndStatus(any(), any(SinistroStatus.class));

    }
}
