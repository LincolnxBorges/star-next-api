package br.com.starprotecaoai.starprotecaoapi.pricing.api;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.CreatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingRuleResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.UpdatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/pricing-rules")
@RequiredArgsConstructor
@Tag(name = "Regras de Preço", description = "Gerenciamento de regras de precificação")
public class PricingRuleController {

    private final PricingRuleService pricingRuleService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Listar regras de preço")
    public ResponseEntity<List<PricingRuleResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(pricingRuleService.listActive(unitId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Criar regra de preço")
    public ResponseEntity<PricingRuleResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreatePricingRuleRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(pricingRuleService.create(tenantId, unitId, request));
    }

    @PutMapping("/{ruleId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Substituir regra de preço",
            description = "Substituição completa: os campos obrigatórios são os do create; adhesionFee "
                    + "ausente ou nulo remove a adesão da regra.")
    public ResponseEntity<PricingRuleResponse> update(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID ruleId,
            @Valid @RequestBody UpdatePricingRuleRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(pricingRuleService.update(unitId, ruleId, request));
    }

    @DeleteMapping("/{ruleId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Excluir regra de preço")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID ruleId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        pricingRuleService.delete(unitId, ruleId);
        return ResponseEntity.noContent().build();
    }
}
