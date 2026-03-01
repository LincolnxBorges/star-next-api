package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.config.StorageConfig;
import jakarta.annotation.PostConstruct;
import lombok.RequiredArgsConstructor;
import org.springframework.core.io.Resource;
import org.springframework.core.io.UrlResource;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.net.MalformedURLException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.nio.file.StandardCopyOption;
import java.util.UUID;

@Service
@RequiredArgsConstructor
public class StorageService {

    private final StorageConfig storageConfig;
    private Path rootLocation;

    @PostConstruct
    public void init() {
        rootLocation = Paths.get(storageConfig.getPath()).toAbsolutePath().normalize();
        try {
            Files.createDirectories(rootLocation);
        } catch (IOException e) {
            throw new IllegalStateException("Could not create storage directory: " + rootLocation, e);
        }
    }

    public String store(MultipartFile file, String subPath) {
        String filename = UUID.randomUUID() + "_" + file.getOriginalFilename();
        Path targetDir = rootLocation.resolve(subPath).normalize();

        try {
            Files.createDirectories(targetDir);
            Path targetFile = targetDir.resolve(filename).normalize();

            if (!targetFile.startsWith(rootLocation)) {
                throw new IllegalArgumentException("Cannot store file outside storage directory");
            }

            Files.copy(file.getInputStream(), targetFile, StandardCopyOption.REPLACE_EXISTING);
            return subPath + "/" + filename;
        } catch (IOException e) {
            throw new IllegalStateException("Failed to store file: " + filename, e);
        }
    }

    public Resource load(String relativePath) {
        try {
            Path file = rootLocation.resolve(relativePath).normalize();

            if (!file.startsWith(rootLocation)) {
                throw new IllegalArgumentException("Cannot access file outside storage directory");
            }

            Resource resource = new UrlResource(file.toUri());
            if (!resource.exists() || !resource.isReadable()) {
                throw new IllegalStateException("File not found: " + relativePath);
            }
            return resource;
        } catch (MalformedURLException e) {
            throw new IllegalStateException("File not found: " + relativePath, e);
        }
    }

    public void delete(String relativePath) {
        try {
            Path file = rootLocation.resolve(relativePath).normalize();

            if (!file.startsWith(rootLocation)) {
                throw new IllegalArgumentException("Cannot delete file outside storage directory");
            }

            Files.deleteIfExists(file);
        } catch (IOException e) {
            throw new IllegalStateException("Failed to delete file: " + relativePath, e);
        }
    }
}
