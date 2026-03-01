package br.com.starprotecaoai.starprotecaoapi.audit.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.audit.domain.entity.AuditLog;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.OffsetDateTime;
import java.util.UUID;

public interface AuditLogRepository extends JpaRepository<AuditLog, UUID> {

    @Query("""
            SELECT a FROM AuditLog a
            WHERE a.tenantId = :tenantId
            AND (:entityType IS NULL OR a.entityType = :entityType)
            AND (:entityId IS NULL OR a.entityId = :entityId)
            AND (:userId IS NULL OR a.userId = :userId)
            AND (:startDate IS NULL OR a.createdAt >= :startDate)
            AND (:endDate IS NULL OR a.createdAt <= :endDate)
            """)
    Page<AuditLog> findByFilters(
            @Param("tenantId") UUID tenantId,
            @Param("entityType") AuditEntityType entityType,
            @Param("entityId") UUID entityId,
            @Param("userId") UUID userId,
            @Param("startDate") OffsetDateTime startDate,
            @Param("endDate") OffsetDateTime endDate,
            Pageable pageable);
}
