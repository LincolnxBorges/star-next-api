package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.config.StorageConfig;
import br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionSynchronization;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.multipart.MultipartFile;
import software.amazon.awssdk.auth.credentials.AwsBasicCredentials;
import software.amazon.awssdk.auth.credentials.StaticCredentialsProvider;
import software.amazon.awssdk.core.sync.RequestBody;
import software.amazon.awssdk.regions.Region;
import software.amazon.awssdk.services.s3.S3Client;
import software.amazon.awssdk.services.s3.model.*;

import java.io.IOException;
import java.net.URI;
import java.util.UUID;

@Service
@ConditionalOnExpression("!'${app.storage.access-key:}'.isBlank()")
@RequiredArgsConstructor
public class StorageService {

    private final StorageConfig storageConfig;
    private S3Client s3Client;

    @PostConstruct
    public void init() {
        var builder = S3Client.builder()
                .region(Region.of(storageConfig.getRegion()))
                .credentialsProvider(StaticCredentialsProvider.create(
                        AwsBasicCredentials.create(
                                storageConfig.getAccessKey(),
                                storageConfig.getSecretKey())));

        if (storageConfig.getEndpoint() != null && !storageConfig.getEndpoint().isBlank()) {
            builder.endpointOverride(URI.create(storageConfig.getEndpoint()))
                    .forcePathStyle(true);
        }

        s3Client = builder.build();
    }

    public String store(MultipartFile file, String subPath) {
        // Sanitiza só o nome do arquivo (controlado pelo cliente); subPath é montado server-side
        // (tenantId/pasta) e pode conter '/'.
        String filename = UUID.randomUUID() + "_" + Sanitizer.safePathSegment(file.getOriginalFilename());
        String key = subPath + "/" + filename;

        try {
            // Objetos ficam PRIVADOS: são servidos exclusivamente pelo proxy da API (/files/{id} e
            // download de documento de sinistro). ACL pública deixava dados sensíveis (CNH/BO/fotos)
            // world-readable direto no bucket, sem passar pela autorização da API.
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(storageConfig.getBucket())
                    .key(key)
                    .contentType(file.getContentType())
                    .build();

            s3Client.putObject(putRequest, RequestBody.fromInputStream(file.getInputStream(), file.getSize()));

            return key;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store file: " + filename, e);
        }
    }

    public Resource load(String relativePath) {
        GetObjectRequest getRequest = GetObjectRequest.builder()
                .bucket(storageConfig.getBucket())
                .key(relativePath)
                .build();

        return new InputStreamResource(s3Client.getObject(getRequest));
    }

    public void delete(String relativePath) {
        DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                .bucket(storageConfig.getBucket())
                .key(relativePath)
                .build();

        s3Client.deleteObject(deleteRequest);
    }

    /**
     * Remove o objeto só DEPOIS do commit da transação corrente. Evita o metadado órfão (linha no
     * banco apontando p/ objeto inexistente) quando um delete faz rollback após o {@code delete} no S3.
     * Sem transação ativa, remove imediatamente (best-effort).
     */
    public void deleteAfterCommit(String relativePath) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCommit() {
                    delete(relativePath);
                }
            });
        } else {
            delete(relativePath);
        }
    }

    /**
     * Remove o objeto se a transação corrente sofrer ROLLBACK — compensação de um upload cujo INSERT
     * (ou qualquer passo posterior) não persistiu, deixando o objeto órfão no bucket. No commit, não faz nada.
     */
    public void deleteOnRollback(String relativePath) {
        if (TransactionSynchronizationManager.isSynchronizationActive()) {
            TransactionSynchronizationManager.registerSynchronization(new TransactionSynchronization() {
                @Override
                public void afterCompletion(int status) {
                    if (status == STATUS_ROLLED_BACK) {
                        delete(relativePath);
                    }
                }
            });
        }
    }
}
