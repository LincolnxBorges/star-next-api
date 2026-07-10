package br.com.starprotecaoai.starprotecaoapi.dashboard.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.SellerGoal;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerGoalRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.*;

@Service
@RequiredArgsConstructor
@Transactional(readOnly = true)
public class DashboardService {

    private final ContractRepository contractRepository;
    private final QuotationRepository quotationRepository;
    private final SinistroRepository sinistroRepository;
    private final CustomerRepository customerRepository;
    private final SellerRepository sellerRepository;
    private final SellerGoalRepository sellerGoalRepository;

    /** Fuso de negócio usado para montar os limites do período (mês/ano) do dashboard. */
    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    public DashboardResponse getDashboard(UUID tenantId, UUID unitId, int month, int year, CustomUserDetails userDetails) {
        // Janela meio-aberta [primeiro instante do mês, primeiro instante do mês seguinte) no fuso de negócio.
        // Evita perder registros do último segundo do mês e o descasamento de fuso com o default do controller.
        ZoneId zone = ZoneId.of(businessZone);
        OffsetDateTime periodStart = YearMonth.of(year, month).atDay(1).atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime periodEnd = YearMonth.of(year, month).plusMonths(1).atDay(1).atStartOfDay(zone).toOffsetDateTime();

        // SELLER só enxerga o próprio funil — todas as métricas são escopadas ao seu sellerId,
        // em vez das agregações tenant/unit-wide (P1 da auditoria).
        UUID sellerId = "SELLER".equals(userDetails.getRole()) ? resolveSellerId(userDetails) : null;

        OverviewStats overview = sellerId != null
                ? buildSellerOverview(sellerId)
                : buildOverview(tenantId, unitId);
        QuotationStats quotationStats = sellerId != null
                ? buildSellerQuotationStats(sellerId, periodStart, periodEnd)
                : buildQuotationStats(tenantId, unitId, periodStart, periodEnd);
        SinistroStats sinistroStats = sellerId != null
                ? buildSellerSinistroStats(sellerId)
                : buildSinistroStats(tenantId, unitId);
        List<SellerPerformance> sellers = buildSellerPerformance(tenantId, unitId, sellerId, month, year, periodStart, periodEnd);

        return new DashboardResponse(
                new PeriodInfo(month, year),
                overview,
                quotationStats,
                sinistroStats,
                sellers
        );
    }

    private OverviewStats buildOverview(UUID tenantId, UUID unitId) {
        long activeContracts;
        long pendingQuotations;
        long openSinistros;
        long totalCustomers;

        if (unitId != null) {
            activeContracts = contractRepository.countByUnitIdAndStatus(unitId, ContractStatus.ACTIVE);
            pendingQuotations = quotationRepository.countByUnitIdAndStatus(unitId, QuotationStatus.PENDING);
            openSinistros = countOpenSinistrosByUnit(unitId);
            totalCustomers = customerRepository.countByUnitId(unitId);
        } else {
            activeContracts = contractRepository.countByTenantIdAndStatus(tenantId, ContractStatus.ACTIVE);
            pendingQuotations = quotationRepository.countByTenantIdAndStatus(tenantId, QuotationStatus.PENDING);
            openSinistros = countOpenSinistrosByTenant(tenantId);
            totalCustomers = customerRepository.countByTenantId(tenantId);
        }

        return new OverviewStats(activeContracts, pendingQuotations, openSinistros, totalCustomers);
    }

    private long countOpenSinistrosByTenant(UUID tenantId) {
        return sinistroRepository.countByTenantIdAndStatus(tenantId, SinistroStatus.ABERTO)
                + sinistroRepository.countByTenantIdAndStatus(tenantId, SinistroStatus.EM_ANALISE);
    }

    private long countOpenSinistrosByUnit(UUID unitId) {
        return sinistroRepository.countByUnitIdAndStatus(unitId, SinistroStatus.ABERTO)
                + sinistroRepository.countByUnitIdAndStatus(unitId, SinistroStatus.EM_ANALISE);
    }

    private QuotationStats buildQuotationStats(UUID tenantId, UUID unitId, OffsetDateTime start, OffsetDateTime end) {
        List<Object[]> rows = unitId != null
                ? quotationRepository.countGroupedByStatusForUnitInPeriod(unitId, start, end)
                : quotationRepository.countGroupedByStatusForTenantInPeriod(tenantId, start, end);
        return toQuotationStats(toQuotationStatusMap(rows));
    }

    private SinistroStats buildSinistroStats(UUID tenantId, UUID unitId) {
        List<Object[]> rows = unitId != null
                ? sinistroRepository.countGroupedByStatusForUnit(unitId)
                : sinistroRepository.countGroupedByStatusForTenant(tenantId);
        return toSinistroStats(toSinistroStatusMap(rows));
    }

    private List<SellerPerformance> buildSellerPerformance(UUID tenantId, UUID unitId, UUID sellerId,
                                                           int month, int year,
                                                           OffsetDateTime start, OffsetDateTime end) {
        // Carrega os vendedores com JOIN FETCH do user (sem N+1 do nome) e escopados à unidade quando informada.
        List<Seller> activeSellers = unitId != null
                ? sellerRepository.findAllWithUserByTenantIdAndUnitIdAndStatus(tenantId, unitId, SellerStatus.ACTIVE)
                : sellerRepository.findAllWithUserByTenantIdAndStatus(tenantId, SellerStatus.ACTIVE);

        // SELLER só vê a própria performance — nunca a de outros vendedores.
        if (sellerId != null) {
            activeSellers = activeSellers.stream()
                    .filter(s -> s.getId().equals(sellerId))
                    .toList();
        }

        Map<UUID, SellerGoal> goalsMap = new HashMap<>();
        sellerGoalRepository.findAllByTenantIdAndMonthAndYear(tenantId, month, year)
                .forEach(g -> goalsMap.put(g.getSeller().getId(), g));

        // Uma única agregação por (vendedor, status) no período, em vez de N×S counts (N+1 do dashboard).
        Map<UUID, Map<QuotationStatus, Long>> countsBySeller = loadSellerStatusCounts(tenantId, unitId, sellerId, start, end);

        List<SellerPerformance> performances = new ArrayList<>();
        for (Seller seller : activeSellers) {
            Map<QuotationStatus, Long> counts = countsBySeller.getOrDefault(seller.getId(), Map.of());
            long assigned = counts.values().stream().mapToLong(Long::longValue).sum();
            long converted = counts.getOrDefault(QuotationStatus.CONVERTED, 0L);

            double convRate = assigned > 0
                    ? Math.round(converted * 10000.0 / assigned) / 100.0
                    : 0.0;

            SellerGoal goal = goalsMap.get(seller.getId());
            int goalTarget = goal != null ? goal.getTargetAccepted() : 0;
            double goalProgress = goalTarget > 0
                    ? Math.round(converted * 10000.0 / goalTarget) / 100.0
                    : 0.0;

            performances.add(new SellerPerformance(
                    seller.getId(),
                    seller.getUser().getFullName(),
                    assigned,
                    converted,
                    convRate,
                    goalTarget,
                    converted,
                    goalProgress
            ));
        }

        return performances;
    }

    /** Mapa {sellerId → {status → count}} das cotações do período, escopado a tenant/unit/seller. */
    private Map<UUID, Map<QuotationStatus, Long>> loadSellerStatusCounts(UUID tenantId, UUID unitId, UUID sellerId,
                                                                         OffsetDateTime start, OffsetDateTime end) {
        Map<UUID, Map<QuotationStatus, Long>> bySeller = new HashMap<>();
        if (sellerId != null) {
            // Linhas [status, count] de um único vendedor — mantém o escopo do SELLER sem tocar agregações do tenant.
            bySeller.put(sellerId, toQuotationStatusMap(
                    quotationRepository.countGroupedByStatusForSellerInPeriod(sellerId, start, end)));
        } else {
            List<Object[]> rows = unitId != null
                    ? quotationRepository.countGroupedBySellerAndStatusForUnitInPeriod(unitId, start, end)
                    : quotationRepository.countGroupedBySellerAndStatusForTenantInPeriod(tenantId, start, end);
            for (Object[] r : rows) {
                UUID sId = (UUID) r[0];
                if (sId == null) continue;
                bySeller.computeIfAbsent(sId, k -> new EnumMap<>(QuotationStatus.class))
                        .put((QuotationStatus) r[1], (Long) r[2]);
            }
        }
        return bySeller;
    }

    // --- Escopo por vendedor (dashboard de um SELLER) ---

    private UUID resolveSellerId(CustomUserDetails userDetails) {
        return sellerRepository.findByUserIdAndTenantId(userDetails.getUserId(), userDetails.getTenantId())
                .orElseThrow(() -> new EntityNotFoundException("Seller record not found for current user"))
                .getId();
    }

    private OverviewStats buildSellerOverview(UUID sellerId) {
        long activeContracts = contractRepository.countBySellerIdAndStatus(sellerId, ContractStatus.ACTIVE);
        long pendingQuotations = quotationRepository.countBySellerIdAndStatus(sellerId, QuotationStatus.PENDING);
        long openSinistros = sinistroRepository.countBySellerViaContractAndStatus(sellerId, SinistroStatus.ABERTO)
                + sinistroRepository.countBySellerViaContractAndStatus(sellerId, SinistroStatus.EM_ANALISE);
        long totalCustomers = quotationRepository.countDistinctCustomersBySellerId(sellerId);

        return new OverviewStats(activeContracts, pendingQuotations, openSinistros, totalCustomers);
    }

    private QuotationStats buildSellerQuotationStats(UUID sellerId, OffsetDateTime start, OffsetDateTime end) {
        List<Object[]> rows = quotationRepository.countGroupedByStatusForSellerInPeriod(sellerId, start, end);
        return toQuotationStats(toQuotationStatusMap(rows));
    }

    private SinistroStats buildSellerSinistroStats(UUID sellerId) {
        List<Object[]> rows = sinistroRepository.countGroupedByStatusForSellerViaContract(sellerId);
        return toSinistroStats(toSinistroStatusMap(rows));
    }

    // --- Mapeamento das linhas agregadas [status, count] para os DTOs (preenche zeros em ordem de enum) ---

    private Map<QuotationStatus, Long> toQuotationStatusMap(List<Object[]> rows) {
        Map<QuotationStatus, Long> map = new EnumMap<>(QuotationStatus.class);
        for (Object[] r : rows) {
            map.put((QuotationStatus) r[0], (Long) r[1]);
        }
        return map;
    }

    private Map<SinistroStatus, Long> toSinistroStatusMap(List<Object[]> rows) {
        Map<SinistroStatus, Long> map = new EnumMap<>(SinistroStatus.class);
        for (Object[] r : rows) {
            map.put((SinistroStatus) r[0], (Long) r[1]);
        }
        return map;
    }

    private QuotationStats toQuotationStats(Map<QuotationStatus, Long> counts) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;
        for (QuotationStatus status : QuotationStatus.values()) {
            long count = counts.getOrDefault(status, 0L);
            byStatus.put(status.name(), count);
            total += count;
        }

        double conversionRate = total > 0
                ? Math.round(byStatus.getOrDefault(QuotationStatus.CONVERTED.name(), 0L) * 10000.0 / total) / 100.0
                : 0.0;

        return new QuotationStats(total, byStatus, conversionRate);
    }

    private SinistroStats toSinistroStats(Map<SinistroStatus, Long> counts) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long open = 0;
        for (SinistroStatus status : SinistroStatus.values()) {
            long count = counts.getOrDefault(status, 0L);
            byStatus.put(status.name(), count);
            if (status == SinistroStatus.ABERTO || status == SinistroStatus.EM_ANALISE) {
                open += count;
            }
        }

        return new SinistroStats(open, byStatus);
    }
}
