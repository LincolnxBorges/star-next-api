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
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneOffset;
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

    public DashboardResponse getDashboard(UUID tenantId, UUID unitId, int month, int year, CustomUserDetails userDetails) {
        OffsetDateTime periodStart = YearMonth.of(year, month).atDay(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime periodEnd = YearMonth.of(year, month).atEndOfMonth().atTime(23, 59, 59).atOffset(ZoneOffset.UTC);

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
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;

        for (QuotationStatus status : QuotationStatus.values()) {
            long count;
            if (unitId != null) {
                count = quotationRepository.countByUnitIdAndStatusAndCreatedAtBetween(unitId, status, start, end);
            } else {
                count = quotationRepository.countByTenantIdAndStatusAndCreatedAtBetween(tenantId, status, start, end);
            }
            byStatus.put(status.name(), count);
            total += count;
        }

        double conversionRate = total > 0
                ? Math.round(byStatus.getOrDefault("CONVERTED", 0L) * 10000.0 / total) / 100.0
                : 0.0;

        return new QuotationStats(total, byStatus, conversionRate);
    }

    private SinistroStats buildSinistroStats(UUID tenantId, UUID unitId) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long open = 0;

        for (SinistroStatus status : SinistroStatus.values()) {
            long count;
            if (unitId != null) {
                count = sinistroRepository.countByUnitIdAndStatus(unitId, status);
            } else {
                count = sinistroRepository.countByTenantIdAndStatus(tenantId, status);
            }
            byStatus.put(status.name(), count);
            if (status == SinistroStatus.ABERTO || status == SinistroStatus.EM_ANALISE) {
                open += count;
            }
        }

        return new SinistroStats(open, byStatus);
    }

    private List<SellerPerformance> buildSellerPerformance(UUID tenantId, UUID unitId, UUID sellerId,
                                                           int month, int year,
                                                           OffsetDateTime start, OffsetDateTime end) {
        List<Seller> activeSellers = sellerRepository.findAllByTenantIdAndStatus(tenantId, SellerStatus.ACTIVE);

        // SELLER só vê a própria performance — nunca a de outros vendedores.
        if (sellerId != null) {
            activeSellers = activeSellers.stream()
                    .filter(s -> s.getId().equals(sellerId))
                    .toList();
        }
        Map<UUID, SellerGoal> goalsMap = new HashMap<>();
        sellerGoalRepository.findAllByTenantIdAndMonthAndYear(tenantId, month, year)
                .forEach(g -> goalsMap.put(g.getSeller().getId(), g));

        List<SellerPerformance> performances = new ArrayList<>();

        for (Seller seller : activeSellers) {
            long assigned;
            long converted;

            if (unitId != null) {
                assigned = countSellerQuotationsInPeriodByUnit(unitId, seller.getId(), start, end);
                converted = quotationRepository.countByUnitIdAndSellerIdAndStatusAndCreatedAtBetween(
                        unitId, seller.getId(), QuotationStatus.CONVERTED, start, end);
            } else {
                assigned = countSellerQuotationsInPeriodByTenant(tenantId, seller.getId(), start, end);
                converted = quotationRepository.countByTenantIdAndSellerIdAndStatusAndCreatedAtBetween(
                        tenantId, seller.getId(), QuotationStatus.CONVERTED, start, end);
            }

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
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long total = 0;

        for (QuotationStatus status : QuotationStatus.values()) {
            long count = quotationRepository.countBySellerIdAndStatusAndCreatedAtBetween(sellerId, status, start, end);
            byStatus.put(status.name(), count);
            total += count;
        }

        double conversionRate = total > 0
                ? Math.round(byStatus.getOrDefault("CONVERTED", 0L) * 10000.0 / total) / 100.0
                : 0.0;

        return new QuotationStats(total, byStatus, conversionRate);
    }

    private SinistroStats buildSellerSinistroStats(UUID sellerId) {
        Map<String, Long> byStatus = new LinkedHashMap<>();
        long open = 0;

        for (SinistroStatus status : SinistroStatus.values()) {
            long count = sinistroRepository.countBySellerViaContractAndStatus(sellerId, status);
            byStatus.put(status.name(), count);
            if (status == SinistroStatus.ABERTO || status == SinistroStatus.EM_ANALISE) {
                open += count;
            }
        }

        return new SinistroStats(open, byStatus);
    }

    private long countSellerQuotationsInPeriodByUnit(UUID unitId, UUID sellerId, OffsetDateTime start, OffsetDateTime end) {
        long total = 0;
        for (QuotationStatus status : QuotationStatus.values()) {
            total += quotationRepository.countByUnitIdAndSellerIdAndStatusAndCreatedAtBetween(unitId, sellerId, status, start, end);
        }
        return total;
    }

    private long countSellerQuotationsInPeriodByTenant(UUID tenantId, UUID sellerId, OffsetDateTime start, OffsetDateTime end) {
        long total = 0;
        for (QuotationStatus status : QuotationStatus.values()) {
            total += quotationRepository.countByTenantIdAndSellerIdAndStatusAndCreatedAtBetween(tenantId, sellerId, status, start, end);
        }
        return total;
    }
}
