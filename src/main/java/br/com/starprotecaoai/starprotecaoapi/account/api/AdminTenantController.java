package br.com.starprotecaoai.starprotecaoapi.account.api;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.TenantResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.service.TenantService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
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

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/admin/tenants")
@PreAuthorize("hasRole('PLATFORM_ADMIN')")
@RequiredArgsConstructor
@Tag(name = "Admin - Tenants", description = "Gerenciamento de tenants (Platform Admin)")
public class AdminTenantController {

    private final TenantService tenantService;

    @Operation(summary = "Listar todos os tenants")
    @GetMapping
    public ResponseEntity<Page<TenantResponse>> listAll(
            @RequestParam(required = false) String search,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        return ResponseEntity.ok(tenantService.listAll(search, pageable));
    }

    @Operation(summary = "Buscar tenant por ID")
    @GetMapping("/{tenantId}")
    public ResponseEntity<TenantResponse> getById(@PathVariable UUID tenantId) {
        return ResponseEntity.ok(tenantService.adminGetById(tenantId));
    }

    @Operation(summary = "Criar tenant")
    @PostMapping
    public ResponseEntity<TenantResponse> create(
            @Valid @RequestBody CreateTenantRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tenantService.create(request, userDetails.getUserId()));
    }

    @Operation(summary = "Atualizar tenant")
    @PutMapping("/{tenantId}")
    public ResponseEntity<TenantResponse> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantRequest request) {
        return ResponseEntity.ok(tenantService.adminUpdate(tenantId, request));
    }

    @Operation(summary = "Desativar tenant")
    @DeleteMapping("/{tenantId}")
    public ResponseEntity<Void> delete(@PathVariable UUID tenantId) {
        tenantService.adminDelete(tenantId);
        return ResponseEntity.noContent().build();
    }
}
