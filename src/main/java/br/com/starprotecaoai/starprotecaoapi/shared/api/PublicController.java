package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.account.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerAddressRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingCalculationResult;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.CreateQuotationRequest;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.dto.QuotationResponse;
import br.com.starprotecaoai.starprotecaoapi.quotation.application.service.QuotationService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupRequest;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleLookupResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.dto.VehicleResponse;
import br.com.starprotecaoai.starprotecaoapi.vehicle.application.service.VehicleLookupService;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.ClientCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/public")
@RequiredArgsConstructor
@Tag(name = "Público", description = "Endpoints públicos para cotação de leads")
public class PublicController {

    private final UnitRepository unitRepository;
    private final QuotationService quotationService;
    private final VehicleLookupService vehicleLookupService;

    @Operation(summary = "Buscar unidade por slug")
    @GetMapping("/units/slug/{slug}")
    @Transactional(readOnly = true)
    public ResponseEntity<UnitPublicResponse> getUnitBySlug(@PathVariable String slug) {
        Unit unit = unitRepository.findBySlugAndActive(slug, true)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        var tenant = unit.getTenant();
        return ResponseEntity.ok(new UnitPublicResponse(
                unit.getId(), unit.getSlug(), unit.getName(),
                tenant.getId(), tenant.getName(), tenant.getLogoUrl(), tenant.getPrimaryColor()));
    }

    @Operation(summary = "Consultar veículo por placa")
    @PostMapping("/units/{unitId}/vehicles/lookup")
    public ResponseEntity<VehicleLookupResponse> lookupVehicle(
            @PathVariable UUID unitId,
            @Valid @RequestBody VehicleLookupRequest request) {

        Unit unit = unitRepository.findById(unitId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));

        return ResponseEntity.ok(vehicleLookupService.lookup(unit.getTenant().getId(), unitId, request));
    }

    @Operation(summary = "Criar cotação pública")
    @PostMapping("/units/{unitId}/quotations")
    public ResponseEntity<QuotationResponse> createQuotation(
            @PathVariable UUID unitId,
            @Valid @RequestBody PublicQuotationRequest request) {

        Unit unit = unitRepository.findById(unitId)
                .orElseThrow(() -> new EntityNotFoundException("Unidade não encontrada"));
        UUID tenantId = unit.getTenant().getId();

        // Recalcula veículo + pricing no servidor a partir da placa (FIPE, blacklist, limite, regra).
        // NUNCA confiar em fipeValue/monthlyFee/adesão enviados no payload público — tudo é reautorizado aqui.
        VehicleLookupResponse lookup = vehicleLookupService.lookup(tenantId, unitId,
                new VehicleLookupRequest(request.plate(), request.clientCategory(), request.usageType()));
        if (!lookup.success()) {
            throw new IllegalArgumentException(lookup.errorMessage() != null
                    ? lookup.errorMessage() : "Não foi possível cotar este veículo");
        }
        VehicleResponse vehicle = lookup.vehicle();
        PricingCalculationResult pricing = lookup.pricing();

        CreateQuotationRequest quotationRequest = new CreateQuotationRequest(
                request.customerName(),
                // Placeholder ÚNICO por lead sem e-mail: um e-mail fixo colapsaria todos os leads sem
                // e-mail da unidade num só Customer (o find-or-create casaria o mesmo registro).
                request.customerEmail() != null
                        ? request.customerEmail()
                        : "lead+" + UUID.randomUUID() + "@semcadastro.com",
                request.customerPhone(),
                null,
                new CreateCustomerAddressRequest(
                        request.cep(), request.street(), request.number(),
                        request.complement(), request.neighborhood(),
                        request.city(), request.state()),
                vehicle.plate(), vehicle.brand(), vehicle.model(), vehicle.year(),
                vehicle.fipeValue(), vehicle.fipeCode(), vehicle.fuel(), vehicle.color(),
                vehicle.category(), request.usageType(),
                pricing.monthlyFee(), pricing.participationQuota(),
                pricing.adesao(), pricing.adesaoComDesconto(),
                null, null
        );

        return ResponseEntity.status(HttpStatus.CREATED)
                .body(quotationService.create(tenantId, unitId, null, quotationRequest));
    }

    // --- DTOs ---

    public record UnitPublicResponse(
            UUID id, String slug, String name,
            UUID tenantId, String tenantName, String tenantLogoUrl, String tenantPrimaryColor
    ) {}

    /**
     * Payload público de cotação. Só carrega o que o lead legitimamente informa: dados de contato,
     * endereço, placa e uso. O veículo (FIPE/marca/modelo/categoria) e todo o pricing são recomputados
     * no servidor via {@code VehicleLookupService} — valores monetários enviados pelo cliente são ignorados.
     * {@code clientCategory} é uma dica opcional para a categorização (o servidor cai em fallback se ausente).
     */
    public record PublicQuotationRequest(
            @NotBlank String customerName,
            String customerEmail,
            @NotBlank String customerPhone,
            @NotBlank String cep,
            @NotBlank String street,
            @NotBlank String number,
            String complement,
            @NotBlank String neighborhood,
            @NotBlank String city,
            @NotBlank String state,
            @NotBlank String plate,
            @NotNull UsageType usageType,
            ClientCategory clientCategory
    ) {}
}
