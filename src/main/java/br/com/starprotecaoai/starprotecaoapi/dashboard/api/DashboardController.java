package br.com.starprotecaoai.starprotecaoapi.dashboard.api;

import br.com.starprotecaoai.starprotecaoapi.dashboard.application.dto.DashboardResponse;
import br.com.starprotecaoai.starprotecaoapi.dashboard.application.service.DashboardService;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/dashboard")
@RequiredArgsConstructor
@Tag(name = "Dashboard", description = "Indicadores e métricas do dashboard")
public class DashboardController {

    private final DashboardService dashboardService;
    private final DataScopeResolver dataScopeResolver;

    /** Fuso de negócio usado para resolver o mês/ano corrente quando não informados. */
    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Obter indicadores do dashboard")
    public ResponseEntity<DashboardResponse> getDashboard(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @RequestParam(required = false) UUID unitId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {

        // Valida e resolve numa chamada: sem unitId o recorte é a operadora inteira (só OWNER/ADMIN),
        // exceto para o vendedor, que enxerga os próprios registros em todas as unidades.
        DataScope scope = dataScopeResolver.forUnitOrTenant(tenantId, unitId, userDetails);

        YearMonth now = YearMonth.now(ZoneId.of(businessZone));
        int resolvedMonth = month != null ? month : now.getMonthValue();
        int resolvedYear = year != null ? year : now.getYear();

        DashboardResponse response = dashboardService.getDashboard(scope, resolvedMonth, resolvedYear);
        return ResponseEntity.ok(response);
    }
}
