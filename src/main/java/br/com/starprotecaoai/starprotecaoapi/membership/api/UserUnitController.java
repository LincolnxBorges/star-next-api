package br.com.starprotecaoai.starprotecaoapi.membership.api;

import br.com.starprotecaoai.starprotecaoapi.unit.application.dto.UnitResponse;
import br.com.starprotecaoai.starprotecaoapi.membership.application.service.UserUnitService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/users/{userId}/units")
@RequiredArgsConstructor
public class UserUnitController {

    private final UserUnitService userUnitService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    public ResponseEntity<List<UnitResponse>> getAssignments(
            @PathVariable UUID tenantId, @PathVariable UUID userId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(userUnitService.getAssignments(tenantId, userId));
    }

    @PostMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<UnitResponse> assign(
            @PathVariable UUID tenantId, @PathVariable UUID userId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(userUnitService.assign(tenantId, userId, unitId));
    }

    @DeleteMapping("/{unitId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> remove(
            @PathVariable UUID tenantId, @PathVariable UUID userId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        userUnitService.remove(tenantId, userId, unitId);
        return ResponseEntity.noContent().build();
    }
}
