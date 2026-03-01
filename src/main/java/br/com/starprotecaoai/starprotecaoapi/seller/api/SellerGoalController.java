package br.com.starprotecaoai.starprotecaoapi.seller.api;

import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.SellerWithGoalResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.SetSellerGoalRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.SellerGoalService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/sellers/goals")
@RequiredArgsConstructor
@Tag(name = "Metas de Vendedores", description = "Gerenciamento de metas de vendedores")
public class SellerGoalController {

    private final SellerGoalService sellerGoalService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Listar vendedores com metas por mês e ano")
    public ResponseEntity<List<SellerWithGoalResponse>> listSellersWithGoals(
            @PathVariable UUID tenantId,
            @RequestParam int month,
            @RequestParam int year) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerGoalService.listSellersWithGoals(tenantId, month, year));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Definir meta de vendedor")
    public ResponseEntity<SellerWithGoalResponse> setGoal(
            @PathVariable UUID tenantId,
            @Valid @RequestBody SetSellerGoalRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(sellerGoalService.setGoal(tenantId, request));
    }

    @DeleteMapping("/{goalId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Excluir meta de vendedor")
    public ResponseEntity<Void> deleteGoal(
            @PathVariable UUID tenantId,
            @PathVariable UUID goalId) {
        tenantAccessValidator.validateAccess(tenantId);
        sellerGoalService.deleteGoal(tenantId, goalId);
        return ResponseEntity.noContent().build();
    }
}
