package br.com.starprotecaoai.starprotecaoapi.vehicle.api;

import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/vehicles")
@RequiredArgsConstructor
@Tag(name = "Veículos", description = "Consulta de veículos")
public class VehicleLookupController {

    private final VehicleLookupService vehicleLookupService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping("/lookup")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Consultar veículo por placa ou chassi")
    public ResponseEntity<VehicleLookupResponse> lookup(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody VehicleLookupRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(vehicleLookupService.lookup(tenantId, unitId, request));
    }
}
