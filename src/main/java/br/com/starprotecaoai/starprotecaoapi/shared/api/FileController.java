package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.FileResourceResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.application.service.FileService;
import br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.StorageService;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.io.Resource;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/files")
@ConditionalOnBean(StorageService.class)
@RequiredArgsConstructor
@Tag(name = "Arquivos", description = "Upload e gerenciamento de arquivos")
public class FileController {

    private final FileService fileService;
    private final TenantAccessValidator tenantAccessValidator;

    @Operation(summary = "Upload de arquivo")
    @PostMapping
    public ResponseEntity<FileResourceResponse> upload(
            @PathVariable UUID tenantId,
            @RequestParam("file") MultipartFile file,
            @RequestParam(value = "folder", required = false) String folder) {
        tenantAccessValidator.validateAccess(tenantId);
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(fileService.upload(tenantId, file, folder));
    }

    @Operation(summary = "Download de arquivo (público)")
    @GetMapping("/{fileId}")
    public ResponseEntity<Resource> download(
            @PathVariable UUID tenantId, @PathVariable UUID fileId) {
        var result = fileService.download(tenantId, fileId);
        return ResponseEntity.ok()
                .header(HttpHeaders.CONTENT_TYPE, result.contentType())
                .header(HttpHeaders.CONTENT_DISPOSITION,
                        "inline; filename=\"" + Sanitizer.headerFilename(result.filename()) + "\"")
                .header(HttpHeaders.CACHE_CONTROL, "private, max-age=31536000, immutable")
                .body(result.resource());
    }

    @Operation(summary = "Excluir arquivo")
    @DeleteMapping("/{fileId}")
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Void> delete(
            @PathVariable UUID tenantId, @PathVariable UUID fileId) {
        tenantAccessValidator.validateAccess(tenantId);
        fileService.delete(tenantId, fileId);
        return ResponseEntity.noContent().build();
    }
}
