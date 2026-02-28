package br.com.starprotecaoai.starprotecaoapi.api.controller;

import br.com.starprotecaoai.starprotecaoapi.application.dto.unit.CreateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.application.dto.unit.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.application.dto.unit.UpdateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.application.service.UnitService;
import br.com.starprotecaoai.starprotecaoapi.infrastructure.security.TenantAccessValidator;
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
@RequestMapping("/api/v1/tenants/{tenantId}/units")
@RequiredArgsConstructor
public class UnitController {

    private final UnitService unitService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UnitResponse> create(
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateUnitRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(unitService.create(tenantId, request));
    }

    @GetMapping
    public ResponseEntity<Page<UnitResponse>> list(
            @PathVariable UUID tenantId, Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.listByTenant(tenantId, pageable));
    }

    @GetMapping("/{unitId}")
    public ResponseEntity<UnitResponse> getById(
            @PathVariable UUID tenantId, @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.getById(tenantId, unitId));
    }

    @PutMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UnitResponse> update(
            @PathVariable UUID tenantId, @PathVariable UUID unitId,
            @Valid @RequestBody UpdateUnitRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.update(tenantId, unitId, request));
    }

    @DeleteMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> deactivate(
            @PathVariable UUID tenantId, @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        unitService.deactivate(tenantId, unitId);
        return ResponseEntity.noContent().build();
    }
}
