package br.com.starprotecaoai.starprotecaoapi.ai.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Registro append-only de UMA invocação de tool pelo gateway (segue o padrão de {@code AuditLog}:
 * entidade standalone, sem {@code BaseEntity} — auditoria não sofre update nem versionamento).
 * Gravado de forma síncrona para TODO resultado (SUCCESS/DENIED/ERROR).
 */
@Entity
@Table(name = "ai_tool_invocation")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AiToolInvocation {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    // Nullable: escopo tenant-wide não tem unidade única; escopo de sistema (fase proativa) idem.
    @Column(name = "unit_id")
    private UUID unitId;

    // Nullable: reservado p/ a fase proativa (job sem usuário autenticado).
    @Column(name = "user_id")
    private UUID userId;

    @Column(name = "tool_name", nullable = false, length = 100)
    private String toolName;

    @Enumerated(EnumType.STRING)
    @Column(nullable = false, length = 20)
    private AiInvocationOutcome outcome;

    @Enumerated(EnumType.STRING)
    @Column(name = "scope_kind", nullable = false, length = 10)
    private ScopeKind scopeKind;

    @Column(length = 30)
    private String role;

    @Column(name = "duration_ms")
    private Long durationMs;

    // Motivo da recusa/erro — mensagem enxuta, sem PII nem stacktrace.
    @Column(length = 500)
    private String message;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
