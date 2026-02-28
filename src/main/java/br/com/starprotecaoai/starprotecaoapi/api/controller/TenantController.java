package br.com.starprotecaoai.starprotecaoapi.api.controller;

import br.com.starprotecaoai.starprotecaoapi.application.dto.tenant.CreateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.application.dto.tenant.TenantResponse;
import br.com.starprotecaoai.starprotecaoapi.application.dto.tenant.UpdateTenantRequest;
import br.com.starprotecaoai.starprotecaoapi.application.service.TenantService;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.TenantAccessValidator;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants")
@RequiredArgsConstructor
public class TenantController {

    private final TenantService tenantService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    public ResponseEntity<TenantResponse> create(
            @Valid @RequestBody CreateTenantRequest request,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(tenantService.create(request, userDetails.getUserId()));
    }

    @GetMapping("/me")
    public ResponseEntity<List<TenantResponse>> getMyTenants(
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        return ResponseEntity.ok(tenantService.getMyTenants(userDetails.getUserId()));
    }

    @GetMapping("/{tenantId}")
    public ResponseEntity<TenantResponse> getById(
            @PathVariable UUID tenantId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(tenantService.getById(tenantId));
    }

    @PutMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<TenantResponse> update(
            @PathVariable UUID tenantId,
            @Valid @RequestBody UpdateTenantRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(tenantService.update(tenantId, request));
    }

    @DeleteMapping("/{tenantId}")
    @PreAuthorize("hasRole('OWNER')")
    public ResponseEntity<Void> delete(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateAccess(tenantId);
        tenantService.delete(tenantId);
        return ResponseEntity.noContent().build();
    }
}
