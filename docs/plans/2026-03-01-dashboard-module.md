# Dashboard Module Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Provide a REST endpoint with aggregated metrics (overview KPIs, quotation stats, sinistro stats, seller performance) for a frontend SPA dashboard.

**Architecture:** Add count/aggregation queries to existing repositories. A new `DashboardService` orchestrates queries and builds a `DashboardResponse` record. A single `DashboardController` endpoint handles tenant-wide or unit-scoped requests based on user role.

**Tech Stack:** Spring Boot 4.0.3, Spring Data JPA (JPQL @Query), Java 25 records for DTOs

---

### Task 1: Create dashboard DTOs

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/DashboardResponse.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/OverviewStats.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/QuotationStats.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/SinistroStats.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/SellerPerformance.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/dto/PeriodInfo.java`

**Step 1: Create PeriodInfo record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

public record PeriodInfo(int month, int year) {}
```

**Step 2: Create OverviewStats record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

public record OverviewStats(
    long activeContracts,
    long pendingQuotations,
    long openSinistros,
    long totalCustomers
) {}
```

**Step 3: Create QuotationStats record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.Map;

public record QuotationStats(
    long total,
    Map<String, Long> byStatus,
    double conversionRate
) {}
```

**Step 4: Create SinistroStats record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.Map;

public record SinistroStats(
    long open,
    Map<String, Long> byStatus
) {}
```

**Step 5: Create SellerPerformance record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.UUID;

public record SellerPerformance(
    UUID sellerId,
    String sellerName,
    long quotationsAssigned,
    long quotationsConverted,
    double conversionRate,
    int goalTarget,
    long goalAchieved,
    double goalProgress
) {}
```

**Step 6: Create DashboardResponse record**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto;

import java.util.List;

public record DashboardResponse(
    PeriodInfo period,
    OverviewStats overview,
    QuotationStats quotations,
    SinistroStats sinistros,
    List<SellerPerformance> sellers
) {}
```

**Step 7: Verify compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 8: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/
git commit -m "feat(dashboard): add dashboard DTOs"
```

---

### Task 2: Add aggregation queries to existing repositories

**Files:**
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/domain/repository/ContractRepository.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/repository/QuotationRepository.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/domain/repository/SinistroRepository.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/customer/domain/repository/CustomerRepository.java`

**Step 1: Add count methods to ContractRepository**

Add these methods to `ContractRepository.java`:

```java
// Count by tenant (consolidated)
long countByTenantIdAndStatus(UUID tenantId, ContractStatus status);

// Count by unit (filtered)
long countByUnitIdAndStatus(UUID unitId, ContractStatus status);
```

**Step 2: Add count methods to QuotationRepository**

Add these methods to `QuotationRepository.java` (needs imports for `OffsetDateTime`):

```java
// Count by tenant + status + period
long countByTenantIdAndStatusAndCreatedAtBetween(UUID tenantId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

// Count by unit + status + period
long countByUnitIdAndStatusAndCreatedAtBetween(UUID unitId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

// Count by tenant + seller + status + period
long countByTenantIdAndSellerIdAndStatusAndCreatedAtBetween(UUID tenantId, UUID sellerId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);

// Count by unit + seller + status + period
long countByUnitIdAndSellerIdAndStatusAndCreatedAtBetween(UUID unitId, UUID sellerId, QuotationStatus status, OffsetDateTime start, OffsetDateTime end);
```

**Step 3: Add count methods to SinistroRepository**

Add these methods to `SinistroRepository.java`:

```java
// Count by tenant + status (current state, no period filter)
long countByTenantIdAndStatus(UUID tenantId, SinistroStatus status);

// Count by unit + status
long countByUnitIdAndStatus(UUID unitId, SinistroStatus status);
```

**Step 4: Add count methods to CustomerRepository**

Add these methods to `CustomerRepository.java`:

```java
// Count by tenant (consolidated)
long countByTenantId(UUID tenantId);

// Count by unit (filtered)
long countByUnitId(UUID unitId);
```

**Step 5: Verify compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 6: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/domain/repository/ContractRepository.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/repository/QuotationRepository.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/domain/repository/SinistroRepository.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/customer/domain/repository/CustomerRepository.java
git commit -m "feat(dashboard): add aggregation queries to repositories"
```

---

### Task 3: Create DashboardService

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/service/DashboardService.java`

**Context:** The service receives `tenantId`, optional `unitId`, `month`, `year`. It calls the repository count methods and assembles the DTOs. When `unitId` is null, it queries by tenant (consolidated). When present, it queries by unit.

**Step 1: Create DashboardService**

```java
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
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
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

    public DashboardResponse getDashboard(UUID tenantId, UUID unitId, int month, int year) {
        OffsetDateTime periodStart = YearMonth.of(year, month).atDay(1).atStartOfDay().atOffset(ZoneOffset.UTC);
        OffsetDateTime periodEnd = YearMonth.of(year, month).atEndOfMonth().atTime(23, 59, 59).atOffset(ZoneOffset.UTC);

        OverviewStats overview = buildOverview(tenantId, unitId);
        QuotationStats quotationStats = buildQuotationStats(tenantId, unitId, periodStart, periodEnd);
        SinistroStats sinistroStats = buildSinistroStats(tenantId, unitId);
        List<SellerPerformance> sellers = buildSellerPerformance(tenantId, unitId, month, year, periodStart, periodEnd);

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
            pendingQuotations = quotationRepository.countByUnitIdAndSellerIdAndStatus(unitId, null, QuotationStatus.PENDING);
            openSinistros = countOpenSinistrosByUnit(unitId);
            totalCustomers = customerRepository.countByUnitId(unitId);
        } else {
            activeContracts = contractRepository.countByTenantIdAndStatus(tenantId, ContractStatus.ACTIVE);
            pendingQuotations = countPendingQuotationsByTenant(tenantId);
            openSinistros = countOpenSinistrosByTenant(tenantId);
            totalCustomers = customerRepository.countByTenantId(tenantId);
        }

        return new OverviewStats(activeContracts, pendingQuotations, openSinistros, totalCustomers);
    }

    private long countPendingQuotationsByTenant(UUID tenantId) {
        // Use a wide date range to count all pending regardless of date
        OffsetDateTime farPast = OffsetDateTime.of(2000, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        OffsetDateTime farFuture = OffsetDateTime.of(2100, 1, 1, 0, 0, 0, 0, ZoneOffset.UTC);
        return quotationRepository.countByTenantIdAndStatusAndCreatedAtBetween(tenantId, QuotationStatus.PENDING, farPast, farFuture);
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

    private List<SellerPerformance> buildSellerPerformance(UUID tenantId, UUID unitId,
                                                           int month, int year,
                                                           OffsetDateTime start, OffsetDateTime end) {
        List<Seller> activeSellers = sellerRepository.findAllByTenantIdAndStatus(tenantId, SellerStatus.ACTIVE);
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
```

**Step 2: Verify compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/
git commit -m "feat(dashboard): add DashboardService with aggregation logic"
```

---

### Task 4: Create DashboardController

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/api/DashboardController.java`

**Context:** The endpoint is `GET /api/v1/tenants/{tenantId}/dashboard`. It accepts optional `month`, `year`, `unitId` query params. Defaults to current month/year. Uses `TenantAccessValidator` for access control. OWNER/ADMIN/MANAGER/SELLER can access.

**Step 1: Create DashboardController**

```java
package br.com.starprotecaoai.starprotecaoapi.dashboard.api;

import br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto.DashboardResponse;
import br.com.starprotecaoai.starprotecaoapi.dashboard.application.service.DashboardService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/dashboard")
@RequiredArgsConstructor
public class DashboardController {

    private final DashboardService dashboardService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    public ResponseEntity<DashboardResponse> getDashboard(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) UUID unitId) {

        tenantAccessValidator.validateAccess(tenantId);

        YearMonth now = YearMonth.now();
        int resolvedMonth = month != null ? month : now.getMonthValue();
        int resolvedYear = year != null ? year : now.getYear();

        DashboardResponse response = dashboardService.getDashboard(tenantId, unitId, resolvedMonth, resolvedYear);
        return ResponseEntity.ok(response);
    }
}
```

**Step 2: Verify compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/api/DashboardController.java
git commit -m "feat(dashboard): add DashboardController endpoint"
```

---

### Task 5: Fix pending quotations count in overview

**Context:** In Task 3, `buildOverview` uses `countByUnitIdAndSellerIdAndStatus` for pending quotations count per unit, but that method requires a non-null `sellerId`. We need a simpler count method. The existing `countByUnitIdAndSellerIdAndStatus` in `QuotationRepository` doesn't accept null seller. We should use a dedicated count method without seller filter.

**Files:**
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/repository/QuotationRepository.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/service/DashboardService.java`

**Step 1: Add simple count by unit+status to QuotationRepository**

Add to `QuotationRepository.java`:

```java
long countByUnitIdAndStatus(UUID unitId, QuotationStatus status);

long countByTenantIdAndStatus(UUID tenantId, QuotationStatus status);
```

**Step 2: Fix DashboardService.buildOverview**

Replace the `buildOverview` method to use the new simpler counts:

```java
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
```

Also remove the `countPendingQuotationsByTenant` method (no longer needed).

**Step 3: Verify compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/repository/QuotationRepository.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/dashboard/application/service/DashboardService.java
git commit -m "fix(dashboard): use direct count queries for overview pending quotations"
```

---

### Task 6: Verify full compilation and test with curl

**Step 1: Full compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 2: Start the application**

```bash
source <(grep -v '^#' .env | grep -v '^$' | sed 's/^/export /') && ./gradlew bootRun
```

**Step 3: Login as tenant user**

```bash
cat > /tmp/login_owner.json << 'HEREDOC'
{"email":"owner@starprotecao.com.br","password":"Test123!","tenantId":"b0000000-0000-0000-0000-000000000001"}
HEREDOC

OWNER_TOKEN=$(curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H 'Content-Type: application/json' \
  -d @/tmp/login_owner.json | python3 -c "import sys,json; print(json.load(sys.stdin)['accessToken'])")
```

**Step 4: Test dashboard endpoint (default month/year)**

```bash
TENANT="b0000000-0000-0000-0000-000000000001"
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/dashboard" \
  -H "Authorization: Bearer $OWNER_TOKEN" | python3 -m json.tool
```

Expected: 200 with JSON containing `period`, `overview`, `quotations`, `sinistros`, `sellers` fields.

**Step 5: Test with specific month/year**

```bash
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/dashboard?month=3&year=2026" \
  -H "Authorization: Bearer $OWNER_TOKEN" | python3 -m json.tool
```

**Step 6: Test with unitId filter**

```bash
UNIT="d0000000-0000-0000-0000-000000000001"
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/dashboard?unitId=$UNIT" \
  -H "Authorization: Bearer $OWNER_TOKEN" | python3 -m json.tool
```

Expected: Same structure, filtered by unit.
