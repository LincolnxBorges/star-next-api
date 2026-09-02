package br.com.starprotecaoai.starprotecaoapi.contract.api;

import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.ContractResponse;
import br.com.starprotecaoai.starprotecaoapi.contract.application.dto.UpdateContractStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.contract.application.service.ContractService;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/contracts")
@RequiredArgsConstructor
@Tag(name = "Contratos", description = "Gerenciamento de contratos")
public class ContractController {

    private final ContractService contractService;
    private final TenantAccessValidator tenantAccessValidator;
    private final DataScopeResolver dataScopeResolver;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar contratos")
    public ResponseEntity<Page<ContractResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) ContractStatus status,
            @RequestParam(required = false) UUID customerId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(contractService.list(status, customerId, scope, pageable));
    }

    @GetMapping("/{contractId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar contrato por ID")
    public ResponseEntity<ContractResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID contractId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(contractService.getById(contractId, scope));
    }

    @PutMapping("/{contractId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Atualizar status do contrato")
    public ResponseEntity<ContractResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID contractId,
            @Valid @RequestBody UpdateContractStatusRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(contractService.updateStatus(unitId, contractId, request));
    }
}
