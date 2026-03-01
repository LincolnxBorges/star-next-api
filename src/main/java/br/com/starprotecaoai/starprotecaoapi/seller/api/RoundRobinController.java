package br.com.starprotecaoai.starprotecaoapi.seller.api;

import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.ReorderQueueRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.RoundRobinConfigResponse;
import br.com.starprotecaoai.starprotecaoapi.seller.application.dto.UpdateRoundRobinConfigRequest;
import br.com.starprotecaoai.starprotecaoapi.seller.application.service.RoundRobinService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/round-robin")
@RequiredArgsConstructor
public class RoundRobinController {

    private final RoundRobinService roundRobinService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<RoundRobinConfigResponse> getConfigWithQueue(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(roundRobinService.getConfigWithQueue(tenantId, unitId));
    }

    @PutMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<RoundRobinConfigResponse> updateConfig(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody UpdateRoundRobinConfigRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(roundRobinService.updateConfig(tenantId, unitId, request));
    }

    @PutMapping("/queue")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<RoundRobinConfigResponse> reorderQueue(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody ReorderQueueRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(roundRobinService.reorderQueue(tenantId, unitId, request));
    }

    @PostMapping("/queue/reset")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<RoundRobinConfigResponse> resetQueue(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(roundRobinService.resetQueue(tenantId, unitId));
    }
}
