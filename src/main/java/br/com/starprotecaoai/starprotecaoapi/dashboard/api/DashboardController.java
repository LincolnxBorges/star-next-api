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
