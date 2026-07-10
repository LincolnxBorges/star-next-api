package br.com.starprotecaoai.starprotecaoapi.dashboard.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto.DashboardResponse;
import br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto.SellerPerformance;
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
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.OffsetDateTime;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * Valida o mapeamento das agregações GROUP BY do dashboard: mapa por status preenchido com zeros em
 * ordem de enum, totais e taxa de conversão, performance por vendedor a partir das linhas agregadas,
 * e os limites meio-abertos do período no fuso de negócio.
 */
@ExtendWith(MockitoExtension.class)
class DashboardServiceAggregationTest {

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

    private CustomUserDetails admin() {
        return new CustomUserDetails(userId, "a@x.com", "hash", tenantId, "ADMIN", List.of(), true, false);
    }

    @Test
    void quotationStatsFillsAllStatusesWithZerosAndComputesRate() {
        when(quotationRepository.countGroupedByStatusForTenantInPeriod(eq(tenantId), any(), any()))
                .thenReturn(List.of(
                        new Object[]{QuotationStatus.PENDING, 2L},
                        new Object[]{QuotationStatus.CONVERTED, 3L}));

        DashboardResponse resp = service.getDashboard(tenantId, null, 7, 2026, admin());

        Map<String, Long> byStatus = resp.quotations().byStatus();
        assertEquals(5, byStatus.size()); // todos os status do enum presentes
        assertEquals(2L, byStatus.get("PENDING"));
        assertEquals(3L, byStatus.get("CONVERTED"));
        assertEquals(0L, byStatus.get("APPROVED"));
        assertEquals(0L, byStatus.get("REJECTED"));
        assertEquals(0L, byStatus.get("EXPIRED"));
        assertEquals(5L, resp.quotations().total());
        assertEquals(60.0, resp.quotations().conversionRate()); // 3/5
    }

    @Test
    void periodBoundsAreHalfOpenInBusinessZone() {
        ArgumentCaptor<OffsetDateTime> start = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> end = ArgumentCaptor.forClass(OffsetDateTime.class);

        service.getDashboard(tenantId, null, 7, 2026, admin());

        verify(quotationRepository)
                .countGroupedByStatusForTenantInPeriod(eq(tenantId), start.capture(), end.capture());

        // América/São_Paulo = -03:00; janela [1º de julho, 1º de agosto) — meio-aberta.
        assertTrue(start.getValue().isEqual(OffsetDateTime.parse("2026-07-01T00:00:00-03:00")),
                "start deveria ser o primeiro instante de julho no fuso de negócio, foi " + start.getValue());
        assertTrue(end.getValue().isEqual(OffsetDateTime.parse("2026-08-01T00:00:00-03:00")),
                "end deveria ser o primeiro instante de agosto (exclusivo), foi " + end.getValue());
    }

    @Test
    void sellerPerformanceIsBuiltFromGroupedRows() {
        User user = mock(User.class);
        when(user.getFullName()).thenReturn("Alice");
        Seller seller = mock(Seller.class);
        when(seller.getId()).thenReturn(sellerId);
        when(seller.getUser()).thenReturn(user);

        when(sellerRepository.findAllWithUserByTenantIdAndStatus(eq(tenantId), any()))
                .thenReturn(List.of(seller));
        when(quotationRepository.countGroupedBySellerAndStatusForTenantInPeriod(eq(tenantId), any(), any()))
                .thenReturn(List.of(
                        new Object[]{sellerId, QuotationStatus.CONVERTED, 3L},
                        new Object[]{sellerId, QuotationStatus.PENDING, 1L}));

        DashboardResponse resp = service.getDashboard(tenantId, null, 7, 2026, admin());

        assertEquals(1, resp.sellers().size());
        SellerPerformance p = resp.sellers().getFirst();
        assertEquals("Alice", p.sellerName());
        assertEquals(4L, p.quotationsAssigned()); // 3 + 1
        assertEquals(3L, p.quotationsConverted());
        assertEquals(75.0, p.conversionRate()); // 3/4
    }

    @Test
    void sinistroStatsFillsAllStatusesAndCountsOpen() {
        when(sinistroRepository.countGroupedByStatusForTenant(tenantId))
                .thenReturn(List.of(
                        new Object[]{SinistroStatus.ABERTO, 2L},
                        new Object[]{SinistroStatus.EM_ANALISE, 1L},
                        new Object[]{SinistroStatus.PAGO, 5L}));

        DashboardResponse resp = service.getDashboard(tenantId, null, 7, 2026, admin());

        Map<String, Long> byStatus = resp.sinistros().byStatus();
        assertEquals(5, byStatus.size());
        assertEquals(2L, byStatus.get("ABERTO"));
        assertEquals(1L, byStatus.get("EM_ANALISE"));
        assertEquals(5L, byStatus.get("PAGO"));
        assertEquals(0L, byStatus.get("APROVADO"));
        assertEquals(3L, resp.sinistros().open()); // ABERTO + EM_ANALISE
    }
}
