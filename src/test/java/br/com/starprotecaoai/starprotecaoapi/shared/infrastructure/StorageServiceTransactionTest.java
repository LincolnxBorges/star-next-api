package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.config.StorageConfig;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.test.util.ReflectionTestUtils;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.DeleteObjectRequest;

import java.util.List;

import static org.mockito.Mockito.*;

/**
 * Consistência transacional do StorageService: deleteAfterCommit só apaga o objeto S3 depois do commit
 * (nunca em rollback) e deleteOnRollback só apaga se a transação sofrer rollback (compensação de upload).
 */
class StorageServiceTransactionTest {

    private S3Client s3Client;
    private StorageService storageService;

    @BeforeEach
    void setup() {
        StorageConfig config = mock(StorageConfig.class);
        lenient().when(config.getBucket()).thenReturn("bucket");
        s3Client = mock(S3Client.class);
        storageService = new StorageService(config);
        ReflectionTestUtils.setField(storageService, "s3Client", s3Client);
    }

    @AfterEach
    void tearDown() {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.clearSynchronization();
        }
    }

    @Test
    void deleteAfterCommit_withoutTransaction_deletesImmediately() {
        storageService.deleteAfterCommit("k");
        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void deleteAfterCommit_withTransaction_deletesOnlyAfterCommit() {
        TransactionSynchronizationManager.initSynchronization();

        storageService.deleteAfterCommit("k");
        // nada apagado enquanto a tx está em andamento
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));

        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();
        syncs.forEach(TransactionSynchronization::afterCommit);
        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }

    @Test
    void deleteOnRollback_deletesOnlyWhenRolledBack() {
        TransactionSynchronizationManager.initSynchronization();

        storageService.deleteOnRollback("k");
        List<TransactionSynchronization> syncs = TransactionSynchronizationManager.getSynchronizations();

        // commit → não compensa (objeto persistiu junto com o registro)
        syncs.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_COMMITTED));
        verify(s3Client, never()).deleteObject(any(DeleteObjectRequest.class));

        // rollback → apaga o objeto órfão
        syncs.forEach(s -> s.afterCompletion(TransactionSynchronization.STATUS_ROLLED_BACK));
        verify(s3Client).deleteObject(any(DeleteObjectRequest.class));
    }
}
