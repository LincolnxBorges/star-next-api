package br.com.starprotecaoai.starprotecaoapi.audit.api;

import br.com.starprotecaoai.starprotecaoapi.audit.application.dto.AuditLogResponse;
import br.com.starprotecaoai.starprotecaoapi.audit.application.service.AuditLogService;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/audit-logs")
@RequiredArgsConstructor
@Tag(name = "Auditoria", description = "Consulta de logs de auditoria")
public class AuditLogController {

    private final AuditLogService auditLogService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    @Operation(summary = "Listar logs de auditoria")
    public ResponseEntity<Page<AuditLogResponse>> getAuditLogs(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) AuditEntityType entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) OffsetDateTime startDate,
            @RequestParam(required = false) OffsetDateTime endDate,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {

        tenantAccessValidator.validateAccess(tenantId);

        Page<AuditLogResponse> response = auditLogService.findByFilters(
                tenantId, entityType, entityId, userId, startDate, endDate, pageable);

        return ResponseEntity.ok(response);
    }
}
