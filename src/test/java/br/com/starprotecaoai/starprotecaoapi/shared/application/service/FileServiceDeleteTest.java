package br.com.starprotecaoai.starprotecaoapi.shared.application.service;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.entity.FileResource;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.repository.FileResourceRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.infrastructure.StorageService;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.Mockito.*;

/**
 * O delete de arquivo remove a linha no banco e agenda a remoção do objeto S3 para DEPOIS do commit
 * (deleteAfterCommit) — nunca chama o delete direto no storage dentro da transação.
 */
@ExtendWith(MockitoExtension.class)
class FileServiceDeleteTest {

    @Mock FileResourceRepository fileResourceRepository;
    @Mock StorageService storageService;

    @InjectMocks FileService fileService;

    @Test
    void delete_removesRowThenSchedulesStorageDeleteAfterCommit() {
        UUID tenantId = UUID.randomUUID();
        UUID fileId = UUID.randomUUID();
        FileResource resource = mock(FileResource.class);
        when(resource.getStoredPath()).thenReturn("tenant/key");
        when(fileResourceRepository.findByIdAndTenantId(fileId, tenantId)).thenReturn(Optional.of(resource));

        fileService.delete(tenantId, fileId);

        // banco primeiro, S3 só depois do commit
        var inOrder = inOrder(fileResourceRepository, storageService);
        inOrder.verify(fileResourceRepository).delete(resource);
        inOrder.verify(storageService).deleteAfterCommit("tenant/key");

        // nunca o delete direto (que apagaria antes do commit)
        verify(storageService, never()).delete(any());
    }
}
