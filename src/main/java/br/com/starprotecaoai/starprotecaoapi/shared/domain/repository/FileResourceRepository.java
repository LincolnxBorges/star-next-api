package br.com.starprotecaoai.starprotecaoapi.shared.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.entity.FileResource;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Optional;
import java.util.UUID;

public interface FileResourceRepository extends JpaRepository<FileResource, UUID> {

    Optional<FileResource> findByIdAndTenantId(UUID id, UUID tenantId);
}
