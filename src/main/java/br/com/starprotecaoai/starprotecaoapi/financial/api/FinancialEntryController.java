package br.com.starprotecaoai.starprotecaoapi.financial.api;

import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.CreateFinancialEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialEntryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.FinancialSummaryResponse;
import br.com.starprotecaoai.starprotecaoapi.financial.application.dto.UpdateFinancialEntryStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.financial.application.service.FinancialEntryService;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/financial-entries")
@RequiredArgsConstructor
@Tag(name = "Financeiro", description = "Gerenciamento de lançamentos financeiros")
public class FinancialEntryController {

    private final FinancialEntryService financialEntryService;
    private final TenantAccessValidator tenantAccessValidator;
    private final DataScopeResolver dataScopeResolver;

    /** Fuso de negócio usado para resolver a janela do mês corrente no summary quando não informado. */
    @Value("${app.business-zone:America/Sao_Paulo}")
    private String businessZone;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Criar lançamento financeiro")
    public ResponseEntity<FinancialEntryResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreateFinancialEntryRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(financialEntryService.create(tenantId, unitId, request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar lançamentos financeiros")
    public ResponseEntity<Page<FinancialEntryResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) FinancialEntryStatus status,
            @RequestParam(required = false) FinancialEntryType type,
            @RequestParam(required = false) FinancialDirection direction,
            @RequestParam(required = false) UUID contractId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "dueDate", direction = Sort.Direction.DESC) Pageable pageable) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(
                financialEntryService.list(status, type, direction, contractId, scope, pageable));
    }

    @GetMapping("/summary")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Totais/KPIs dos lançamentos financeiros no mês")
    public ResponseEntity<FinancialSummaryResponse> summary(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) Integer month,
            @RequestParam(required = false) Integer year,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);

        ZoneId zone = ZoneId.of(businessZone);
        YearMonth now = YearMonth.now(zone);
        YearMonth period = YearMonth.of(
                year != null ? year : now.getYear(),
                month != null ? month : now.getMonthValue());
        OffsetDateTime start = period.atDay(1).atStartOfDay(zone).toOffsetDateTime();
        OffsetDateTime end = period.plusMonths(1).atDay(1).atStartOfDay(zone).toOffsetDateTime();

        return ResponseEntity.ok(financialEntryService.summary(start, end, scope));
    }

    @GetMapping("/{entryId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar lançamento financeiro por ID")
    public ResponseEntity<FinancialEntryResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID entryId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(financialEntryService.getById(entryId, scope));
    }

    @PutMapping("/{entryId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Atualizar status do lançamento financeiro")
    public ResponseEntity<FinancialEntryResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID entryId,
            @Valid @RequestBody UpdateFinancialEntryStatusRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(financialEntryService.updateStatus(unitId, entryId, request));
    }
}
