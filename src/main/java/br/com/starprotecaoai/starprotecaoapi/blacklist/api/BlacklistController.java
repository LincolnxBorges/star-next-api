package br.com.starprotecaoai.starprotecaoapi.blacklist.api;

import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.BlacklistEntryResponse;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.CreateBlacklistEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.service.BlacklistService;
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
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/blacklist")
@RequiredArgsConstructor
public class BlacklistController {

    private final BlacklistService blacklistService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<List<BlacklistEntryResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.ok(blacklistService.listActive(unitId));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<BlacklistEntryResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreateBlacklistEntryRequest request) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(blacklistService.create(tenantId, unitId, request));
    }

    @DeleteMapping("/{entryId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID entryId) {
        tenantAccessValidator.validateAccess(tenantId);
        blacklistService.delete(unitId, entryId);
        return ResponseEntity.noContent().build();
    }
}
