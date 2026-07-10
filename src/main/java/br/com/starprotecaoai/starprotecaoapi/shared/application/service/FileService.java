package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.shared.application.dto.FileResourceResponse;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.entity.FileResource;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.repository.FileResourceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.StorageService;
import br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.multipart.MultipartFile;

import java.util.Set;
import java.util.UUID;

@Service
@ConditionalOnBean(StorageService.class)
@RequiredArgsConstructor
public class FileService {

    private final FileResourceRepository fileResourceRepository;
    private final StorageService storageService;

    private static final Set<String> ALLOWED_TYPES = Set.of(
            "image/jpeg", "image/png", "image/gif", "image/webp", "application/pdf"
    );
    private static final long MAX_FILE_SIZE = 10 * 1024 * 1024; // 10MB

    @Transactional
    public FileResourceResponse upload(UUID tenantId, MultipartFile file, String folder) {
        if (file.isEmpty()) {
            throw new IllegalArgumentException("Arquivo vazio");
        }
        if (file.getSize() > MAX_FILE_SIZE) {
            throw new IllegalArgumentException("Arquivo excede o tamanho máximo de 10MB");
        }
        if (file.getContentType() == null || !ALLOWED_TYPES.contains(file.getContentType())) {
            throw new IllegalArgumentException("Tipo de arquivo não permitido. Aceitos: JPEG, PNG, GIF, WebP, PDF");
        }

        String subPath = tenantId.toString();
        if (folder != null && !folder.isBlank()) {
            // Valida o tamanho ANTES de gravar no S3: a coluna folder é VARCHAR(100), então um folder
            // longo faria o INSERT falhar DEPOIS do PUT e deixaria um objeto órfão no bucket.
            if (folder.trim().length() > 100) {
                throw new IllegalArgumentException("folder excede o máximo de 100 caracteres");
            }
            folder = Sanitizer.safePathSegment(folder.trim());
            subPath += "/" + folder;
        }

        String storedPath = storageService.store(file, subPath);
        // Se o INSERT abaixo (ou o commit) falhar, remove o objeto recém-gravado — sem órfão no bucket.
        storageService.deleteOnRollback(storedPath);

        FileResource resource = FileResource.builder()
                .tenantId(tenantId)
                .storedPath(storedPath)
                .originalFilename(file.getOriginalFilename())
                .contentType(file.getContentType())
                .fileSize(file.getSize())
                .folder(folder)
                .build();
        resource = fileResourceRepository.save(resource);

        return toResponse(resource);
    }

    @Transactional(readOnly = true)
    public DownloadResult download(UUID tenantId, UUID fileId) {
        FileResource resource = findOrThrow(fileId, tenantId);
        return new DownloadResult(
                storageService.load(resource.getStoredPath()),
                resource.getContentType(),
                resource.getOriginalFilename()
        );
    }

    public record DownloadResult(Resource resource, String contentType, String filename) {}

    @Transactional
    public void delete(UUID tenantId, UUID fileId) {
        FileResource resource = findOrThrow(fileId, tenantId);
        fileResourceRepository.delete(resource);
        // Só apaga do S3 após o commit: se a transação der rollback, o arquivo continua íntegro
        // (evita a linha órfã apontando p/ objeto inexistente → 500 no download).
        storageService.deleteAfterCommit(resource.getStoredPath());
    }

    private FileResource findOrThrow(UUID fileId, UUID tenantId) {
        return fileResourceRepository.findByIdAndTenantId(fileId, tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Arquivo não encontrado"));
    }

    private FileResourceResponse toResponse(FileResource resource) {
        // Serve via API proxy: /api/v1/tenants/{tenantId}/files/{fileId}
        String url = "/api/v1/tenants/" + resource.getTenantId() + "/files/" + resource.getId();
        return new FileResourceResponse(
                resource.getId(),
                url,
                resource.getOriginalFilename(),
                resource.getContentType(),
                resource.getFileSize(),
                resource.getCreatedAt()
        );
    }
}
