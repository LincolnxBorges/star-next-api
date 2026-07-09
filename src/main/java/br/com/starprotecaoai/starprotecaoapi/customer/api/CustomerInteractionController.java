package br.com.starprotecaoai.starprotecaoapi.customer.api;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CreateCustomerInteractionRequest;
import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CustomerInteractionResponse;
import br.com.starprotecaoai.starprotecaoapi.customer.application.service.CustomerInteractionService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/customers/{customerId}/interactions")
@RequiredArgsConstructor
@Tag(name = "Clientes - Interações", description = "Gerenciamento de interações com clientes")
public class CustomerInteractionController {

    private final CustomerInteractionService interactionService;
    private final TenantAccessValidator tenantAccessValidator;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Criar interação com cliente")
    public ResponseEntity<CustomerInteractionResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @Valid @RequestBody CreateCustomerInteractionRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(interactionService.create(unitId, customerId, userDetails.getUserId(), request));
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar interações do cliente")
    public ResponseEntity<Page<CustomerInteractionResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID customerId,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(interactionService.list(unitId, customerId, pageable));
    }
}
