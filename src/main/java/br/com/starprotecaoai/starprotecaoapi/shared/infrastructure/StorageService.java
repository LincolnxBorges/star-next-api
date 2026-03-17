package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.config.StorageConfig;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.core.io.InputStreamResource;
import org.springframework.core.io.Resource;
import org.springframework.stereotype.Service;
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
        String filename = UUID.randomUUID() + "_" + file.getOriginalFilename();
        String key = subPath + "/" + filename;

        try {
            PutObjectRequest putRequest = PutObjectRequest.builder()
                    .bucket(storageConfig.getBucket())
                    .key(key)
                    .contentType(file.getContentType())
                    .acl(ObjectCannedACL.PUBLIC_READ)
                    .build();

            s3Client.putObject(putRequest, RequestBody.fromInputStream(file.getInputStream(), file.getSize()));

            // Explicitly set ACL after upload (some S3-compatible providers ignore inline ACL)
            try {
                s3Client.putObjectAcl(PutObjectAclRequest.builder()
                        .bucket(storageConfig.getBucket())
                        .key(key)
                        .acl(ObjectCannedACL.PUBLIC_READ)
                        .build());
            } catch (Exception ignored) {
                // ACL may not be supported, object still uploaded
            }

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

    public String getPublicUrl(String key) {
        if (storageConfig.getEndpoint() != null && !storageConfig.getEndpoint().isBlank()) {
            return storageConfig.getEndpoint() + "/" + storageConfig.getBucket() + "/" + key;
        }
        return "https://" + storageConfig.getBucket() + ".s3." + storageConfig.getRegion() + ".amazonaws.com/" + key;
    }

    public void delete(String relativePath) {
        DeleteObjectRequest deleteRequest = DeleteObjectRequest.builder()
                .bucket(storageConfig.getBucket())
                .key(relativePath)
                .build();

        s3Client.deleteObject(deleteRequest);
    }
}
