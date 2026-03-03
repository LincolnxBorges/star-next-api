package br.com.starprotecaoai.starprotecaoapi.account.api;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.CreateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UpdateUnitRequest;
import br.com.starprotecaoai.starprotecaoapi.account.application.service.UnitService;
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
@RequestMapping("/api/v1/tenants/{tenantId}/units")
@RequiredArgsConstructor
@Tag(name = "Unidades", description = "Gerenciamento de unidades")
public class UnitController {

    private final UnitService unitService;
    private final TenantAccessValidator tenantAccessValidator;

    @Operation(summary = "Criar unidade")
    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UnitResponse> create(
            @PathVariable UUID tenantId,
            @Valid @RequestBody CreateUnitRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(unitService.create(tenantId, request));
    }

    @Operation(summary = "Listar unidades")
    @GetMapping
    public ResponseEntity<Page<UnitResponse>> list(
            @PathVariable UUID tenantId, Pageable pageable) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.listByTenant(tenantId, pageable));
    }

    @Operation(summary = "Buscar unidade por slug")
    @GetMapping("/slug/{slug}")
    public ResponseEntity<UnitResponse> getBySlug(
            @PathVariable UUID tenantId, @PathVariable String slug) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.getBySlug(tenantId, slug));
    }

    @Operation(summary = "Buscar unidade por ID")
    @GetMapping("/{unitId}")
    public ResponseEntity<UnitResponse> getById(
            @PathVariable UUID tenantId, @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.getById(tenantId, unitId));
    }

    @Operation(summary = "Atualizar unidade")
    @PutMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UnitResponse> update(
            @PathVariable UUID tenantId, @PathVariable UUID unitId,
            @Valid @RequestBody UpdateUnitRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(unitService.update(tenantId, unitId, request));
    }

    @Operation(summary = "Desativar unidade")
    @DeleteMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> deactivate(
            @PathVariable UUID tenantId, @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        unitService.deactivate(tenantId, unitId);
        return ResponseEntity.noContent().build();
    }
}
