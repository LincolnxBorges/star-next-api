package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.PublicQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.UnitPublicResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.service.PublicQuotationService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
@Tag(name = "Público", description = "Endpoints públicos para cotação de leads")
public class PublicController {

    private final PublicQuotationService publicQuotationService;

    @Operation(summary = "Buscar unidade por slug")
    @GetMapping("/units/slug/{slug}")
    public ResponseEntity<UnitPublicResponse> getUnitBySlug(@PathVariable String slug) {
        return ResponseEntity.ok(publicQuotationService.getUnitBySlug(slug));
    }

    @Operation(summary = "Consultar veículo por placa")
    @PostMapping("/units/{unitId}/vehicles/lookup")
    public ResponseEntity<VehicleLookupResponse> lookupVehicle(
            @PathVariable UUID unitId,
            @Valid @RequestBody VehicleLookupRequest request) {
        return ResponseEntity.ok(publicQuotationService.lookupVehicle(unitId, request));
    }

    @Operation(summary = "Criar cotação pública")
    @PostMapping("/units/{unitId}/quotations")
    public ResponseEntity<QuotationResponse> createQuotation(
            @PathVariable UUID unitId,
            @Valid @RequestBody PublicQuotationRequest request) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(publicQuotationService.createQuotation(unitId, request));
    }
}
