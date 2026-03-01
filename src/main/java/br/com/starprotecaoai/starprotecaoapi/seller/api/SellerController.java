package br.com.starprotecaoai.starprotecaoapi.seller.api;

import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.*;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.SellerService;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sellers")
@RequiredArgsConstructor
@Tag(name = "Vendedores", description = "Gerenciamento de vendedores")
public class SellerController {

    private final SellerService sellerService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Criar vendedor")
    public ResponseEntity<SellerResponse> create(
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateSellerRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(sellerService.create(tenantId, request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Listar vendedores")
    public ResponseEntity<Page<SellerResponse>> list(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) String search,
            @RequestParam(required = false) SellerStatus status,
            Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerService.list(tenantId, search, status, pageable));
    }

    @GetMapping("/{sellerId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Buscar vendedor por ID")
    public ResponseEntity<SellerResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID sellerId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerService.getById(tenantId, sellerId));
    }

    @PutMapping("/{sellerId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Atualizar vendedor")
    public ResponseEntity<SellerResponse> update(
            @PathVariable UUID tenantId,
            @PathVariable UUID sellerId,
            @Valid @RequestBody UpdateSellerRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerService.update(tenantId, sellerId, request));
    }

    @PatchMapping("/{sellerId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Alterar status do vendedor")
    public ResponseEntity<SellerResponse> changeStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID sellerId,
            @Valid @RequestBody ChangeSellerStatusRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerService.changeStatus(tenantId, sellerId, request));
    }

    @PutMapping("/{sellerId}/units")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Atualizar unidades do vendedor")
    public ResponseEntity<SellerResponse> updateUnits(
            @PathVariable UUID tenantId,
            @PathVariable UUID sellerId,
            @Valid @RequestBody UpdateSellerUnitsRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerService.updateUnits(tenantId, sellerId, request));
    }
}
