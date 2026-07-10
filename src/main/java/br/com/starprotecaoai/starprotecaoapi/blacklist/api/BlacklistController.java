package br.com.starprotecaoai.starprotecaoapi.blacklist.api;

import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.BlacklistEntryResponse;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.dto.CreateBlacklistEntryRequest;
import br.com.starprotecaoai.starprotecaoapi.blacklist.application.service.BlacklistService;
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
import org.springframework.web.bind.annotation.*;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/blacklist")
@RequiredArgsConstructor
@Tag(name = "Blacklist", description = "Gerenciamento de blacklist")
public class BlacklistController {

    private final BlacklistService blacklistService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Listar entradas da blacklist")
    public ResponseEntity<Page<BlacklistEntryResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(blacklistService.listActive(unitId, pageable));
    }

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Criar entrada na blacklist")
    public ResponseEntity<BlacklistEntryResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreateBlacklistEntryRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(blacklistService.create(tenantId, unitId, request));
    }

    @DeleteMapping("/{entryId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Excluir entrada da blacklist")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID entryId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        blacklistService.delete(unitId, entryId);
        return ResponseEntity.noContent().build();
    }
}
