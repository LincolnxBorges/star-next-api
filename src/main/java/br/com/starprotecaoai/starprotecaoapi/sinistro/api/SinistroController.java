package br.com.starprotecaoai.starprotecaoapi.sinistro.api;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.security.CustomUserDetails;
import br.com.starprotecaoai.starprotecaoapi.shared.security.DataScopeResolver;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.CreateSinistroRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.SinistroResponse;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.UpdateSinistroStatusRequest;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.service.SinistroService;
import br.com.starprotecaoai.starprotecaoapi.sinistro.application.dto.DocumentDownload;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;
import org.springframework.web.servlet.support.ServletUriComponentsBuilder;

import java.net.URI;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/sinistros")
@RequiredArgsConstructor
@Tag(name = "Sinistros", description = "Gerenciamento de sinistros")
public class SinistroController {

    private final SinistroService sinistroService;
    private final TenantAccessValidator tenantAccessValidator;
    private final DataScopeResolver dataScopeResolver;

    @PostMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Criar sinistro")
    public ResponseEntity<SinistroResponse> create(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @Valid @RequestBody CreateSinistroRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        SinistroResponse response = sinistroService.create(tenantId, unitId, request);
        URI location = ServletUriComponentsBuilder.fromCurrentRequest()
                .path("/{id}")
                .buildAndExpand(response.id())
                .toUri();
        return ResponseEntity.created(location).body(response);
    }

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Listar sinistros")
    public ResponseEntity<Page<SinistroResponse>> list(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @RequestParam(required = false) SinistroStatus status,
            @RequestParam(required = false) UUID contractId,
            @RequestParam(required = false) SinistroType type,
            @AuthenticationPrincipal CustomUserDetails userDetails,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(sinistroService.list(status, contractId, type, scope, pageable));
    }

    @GetMapping("/{sinistroId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Buscar sinistro por ID")
    public ResponseEntity<SinistroResponse> getById(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID sinistroId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(sinistroService.getById(sinistroId, scope));
    }

    @PutMapping("/{sinistroId}/status")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Atualizar status do sinistro")
    public ResponseEntity<SinistroResponse> updateStatus(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID sinistroId,
            @Valid @RequestBody UpdateSinistroStatusRequest request) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        return ResponseEntity.ok(sinistroService.updateStatus(unitId, sinistroId, request));
    }

    @PostMapping("/{sinistroId}/documents")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Enviar documento do sinistro")
    public ResponseEntity<SinistroResponse> uploadDocument(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID sinistroId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "description", required = false) String description,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);
        return ResponseEntity.ok(sinistroService.addDocument(sinistroId, file, description, scope));
    }

    @GetMapping("/{sinistroId}/documents/{docId}/download")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")
    @Operation(summary = "Baixar documento do sinistro")
    public ResponseEntity<Resource> downloadDocument(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID sinistroId,
            @PathVariable UUID docId,
            @AuthenticationPrincipal CustomUserDetails userDetails) {
        DataScope scope = dataScopeResolver.forUnit(tenantId, unitId, userDetails);

        DocumentDownload download = sinistroService.downloadDocument(sinistroId, docId, scope);

        return ResponseEntity.ok()
                .contentType(MediaType.parseMediaType(download.contentType()))
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "attachment; filename=\"" + Sanitizer.headerFilename(download.filename()) + "\"")
                .body(download.resource());
    }

    @DeleteMapping("/{sinistroId}/documents/{docId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER')")
    @Operation(summary = "Excluir documento do sinistro")
    public ResponseEntity<Void> deleteDocument(
            @PathVariable UUID tenantId,
            @PathVariable UUID unitId,
            @PathVariable UUID sinistroId,
            @PathVariable UUID docId) {
        tenantAccessValidator.validateUnitAccess(tenantId, unitId);
        sinistroService.deleteDocument(unitId, sinistroId, docId);
        return ResponseEntity.noContent().build();
    }
}
