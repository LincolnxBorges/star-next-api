package br.com.starprotecaoai.starprotecaoapi.quotation.api;

import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateQuotationStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/quotations")
@RequiredArgsConstructor
public class QuotationController {

    private final QuotationService quotationService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    public ResponseEntity<QuotationResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateQuotationRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(quotationService.create(tenantId, unitId, userDetails.getUserId(), request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    public ResponseEntity<Page<QuotationResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) QuotationStatus status,
            @RequestParam(required = false) UUID sellerId,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(quotationService.list(unitId, status, sellerId, pageable));
    }

    @GetMapping("/{quotationId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    public ResponseEntity<QuotationResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID quotationId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(quotationService.getById(unitId, quotationId));
    }

    @PutMapping("/{quotationId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    public ResponseEntity<QuotationResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID quotationId,
            @Valid @RequestBody UpdateQuotationStatusRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(quotationService.updateStatus(unitId, quotationId, request));
    }
}
