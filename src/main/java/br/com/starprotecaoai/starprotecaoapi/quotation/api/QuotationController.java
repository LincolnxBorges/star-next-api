package br.com.starprotecaoai.starprotecaoapi.quotation.api;

import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.TrafficOrigin;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.UpdateQuotationStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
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

import java.util.Set;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/quotations")
@RequiredArgsConstructor
@Tag(name = "Cotações", description = "Gerenciamento de cotações")
public class QuotationController {

    private final QuotationService quotationService;
    private final TenantAccessValidator tenantAccessValidator;
    private final DataScopeResolver dataScopeResolver;

    private static final Set<String> MANUAL_PRICING_ROLES = Set.of("OWNER", "ADMIN", "MANAGER");

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Criar cotação")
    public ResponseEntity<QuotationResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateQuotationRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                // Origem é decidida aqui, não no corpo: cotação criada por um humano no painel é MANUAL,
        // e nenhum payload pode alegar o contrário.
        .body(quotationService.create(tenantId, unitId, userDetails.getUserId(), request,
                        TrafficOrigin.manual(), canPriceManually(userDetails)));
    }

    /**
     * Preço manual (sem regra de preço para o veículo) é decisão de gestão: SELLER não define o
     * próprio preço. Com regra, o preço vem dela para todos os papéis.
     */
    static boolean canPriceManually(CustomUserDetails userDetails) {
        return userDetails.isPlatformAdmin()
                || MANUAL_PRICING_ROLES.contains(userDetails.getRole());
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar cotações")
    public ResponseEntity<Page<QuotationResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) QuotationStatus status,
            @RequestParam(required = false) UUID sellerId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(quotationService.list(status, sellerId, scope, pageable));
    }

    @GetMapping("/{quotationId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar cotação por ID")
    public ResponseEntity<QuotationResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID quotationId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(quotationService.getById(quotationId, scope));
    }

    @PutMapping("/{quotationId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Atualizar status da cotação")
    public ResponseEntity<QuotationResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID quotationId,
            @Valid @RequestBody UpdateQuotationStatusRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(quotationService.updateStatus(quotationId, request, scope));
    }
}
