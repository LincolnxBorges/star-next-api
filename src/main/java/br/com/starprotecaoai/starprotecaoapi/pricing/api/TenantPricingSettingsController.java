package br.com.starprotecaoai.starprotecaoapi.pricing.api;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsRequest;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.TenantPricingSettingsService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

/**
 * Taxa de participação e desconto da adesão do tenant.
 *
 * <h3>Escopo tenant-wide, não por unidade</h3>
 * A taxa vale para todas as unidades da operadora, então a rota não tem {@code unitId} e o guarda é
 * {@code validateTenantWideAccess} — {@code validateAccess} sozinho deixaria um MANAGER, escopado por
 * unidade, mudar o preço da operadora inteira.
 */
@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/pricing-settings")
@RequiredArgsConstructor
@Tag(name = "Configuração de Preço", description = "Taxa de participação e desconto da adesão por tenant")
public class TenantPricingSettingsController {

    private final TenantPricingSettingsService settingsService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Consultar a taxa de participação e o desconto da adesão do tenant",
            description = "Sem configuração própria, devolve os defaults da plataforma com customized=false.")
    public ResponseEntity<TenantPricingSettingsResponse> get(@PathVariable UUID tenantId) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return ResponseEntity.ok(settingsService.get(tenantId));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Definir a taxa de participação e o desconto da adesão do tenant",
            description = "Cria ou substitui a configuração. Vale para as próximas cotações; as já emitidas "
                    + "mantêm os valores calculados na época.")
    public ResponseEntity<TenantPricingSettingsResponse> upsert(
            @PathVariable UUID tenantId,
            @Valid @RequestBody TenantPricingSettingsRequest request) {
        tenantAccessValidator.validateTenantWideAccess(tenantId);
        return ResponseEntity.ok(settingsService.upsert(tenantId, request));
    }
}
