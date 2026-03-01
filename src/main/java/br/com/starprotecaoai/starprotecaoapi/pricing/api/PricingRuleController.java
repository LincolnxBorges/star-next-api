package br.com.starprotecaoai.starprotecaoapi.pricing.api;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.CreatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingRuleResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.UpdatePricingRuleRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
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
public class PricingRuleController {

    private final PricingRuleService pricingRuleService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<List<PricingRuleResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(pricingRuleService.listActive(unitId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<PricingRuleResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreatePricingRuleRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(pricingRuleService.create(tenantId, unitId, request));
    }

    @PutMapping("/{ruleId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<PricingRuleResponse> update(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID ruleId,
            @Valid @RequestBody UpdatePricingRuleRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(pricingRuleService.update(unitId, ruleId, request));
    }

    @DeleteMapping("/{ruleId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID ruleId) {
        tenantAccessValidator.validateAccess(tenantId);
        pricingRuleService.delete(unitId, ruleId);
        return ResponseEntity.noContent().build();
    }
}
