package br.com.starprotecaoai.starprotecaoapi.shared.domain;

import jakarta.persistence.*;
import lombok.Getter;
import org.hibernate.annotations.CreationTimestamp;
import org.hibernate.annotations.UpdateTimestamp;
import java.time.OffsetDateTime;
import java.util.UUID;

@Getter
@MappedSuperclass
public abstract class BaseEntity {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;

    @UpdateTimestamp
    @Column(name = "updated_at", nullable = false)
    private OffsetDateTime updatedAt;

    /**
     * Optimistic locking. Duas atualizações concorrentes da mesma linha fazem a segunda falhar com
     * {@code OptimisticLockingFailureException} (mapeado para HTTP 409), em vez de sobrescrever
     * silenciosamente (lost update) — protege transições de status, rotação de token, round-robin, etc.
     */
    @Version
    @Column(nullable = false)
    private Long version;
}
