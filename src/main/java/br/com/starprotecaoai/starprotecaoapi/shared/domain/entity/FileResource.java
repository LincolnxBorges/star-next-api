package br.com.starprotecaoai.starprotecaoapi.shared.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.BaseEntity;
import jakarta.persistence.*;
import lombok.*;

import java.util.UUID;

@Entity
@Table(name = "file_resources")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class FileResource extends BaseEntity {

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Column(name = "stored_path", nullable = false, length = 500)
    private String storedPath;

    @Column(name = "original_filename", nullable = false, length = 255)
    private String originalFilename;

    @Column(name = "content_type", nullable = false, length = 100)
    private String contentType;

    @Column(name = "file_size", nullable = false)
    private Long fileSize;

    @Column(length = 100)
    private String folder;
}
