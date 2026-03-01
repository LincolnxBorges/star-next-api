package br.com.starprotecaoai.starprotecaoapi.audit.application.service;

import br.com.starprotecaoai.starprotecaoapi.audit.application.dto.AuditLogResponse;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.entity.AuditLog;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.repository.AuditLogRepository;
import jakarta.persistence.criteria.Predicate;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

@Slf4j
@Service
@RequiredArgsConstructor
public class AuditLogService {

    private final AuditLogRepository auditLogRepository;

    @Transactional
    public void log(UUID tenantId, AuditEntityType entityType, UUID entityId, String entityNumber,
                    String action, String oldValue, String newValue, UUID userId, String userName) {
        AuditLog auditLog = AuditLog.builder()
                .tenantId(tenantId)
                .entityType(entityType)
                .entityId(entityId)
                .entityNumber(entityNumber)
                .action(action)
                .oldValue(oldValue)
                .newValue(newValue)
                .userId(userId)
                .userName(userName)
                .build();

        auditLogRepository.save(auditLog);
        log.info("Audit log: {} {} {} -> {} by {}", entityType, entityNumber, oldValue, newValue, userName);
    }

    @Transactional(readOnly = true)
    public Page<AuditLogResponse> findByFilters(UUID tenantId, AuditEntityType entityType, UUID entityId,
                                                 UUID userId, OffsetDateTime startDate, OffsetDateTime endDate,
                                                 Pageable pageable) {
        Specification<AuditLog> spec = buildSpecification(tenantId, entityType, entityId, userId, startDate, endDate);
        return auditLogRepository.findAll(spec, pageable).map(this::toResponse);
    }

    private Specification<AuditLog> buildSpecification(UUID tenantId, AuditEntityType entityType, UUID entityId,
                                                        UUID userId, OffsetDateTime startDate, OffsetDateTime endDate) {
        return (root, query, cb) -> {
            List<Predicate> predicates = new ArrayList<>();
            predicates.add(cb.equal(root.get("tenantId"), tenantId));

            if (entityType != null) {
                predicates.add(cb.equal(root.get("entityType"), entityType));
            }
            if (entityId != null) {
                predicates.add(cb.equal(root.get("entityId"), entityId));
            }
            if (userId != null) {
                predicates.add(cb.equal(root.get("userId"), userId));
            }
            if (startDate != null) {
                predicates.add(cb.greaterThanOrEqualTo(root.get("createdAt"), startDate));
            }
            if (endDate != null) {
                predicates.add(cb.lessThanOrEqualTo(root.get("createdAt"), endDate));
            }

            return cb.and(predicates.toArray(new Predicate[0]));
        };
    }

    private AuditLogResponse toResponse(AuditLog auditLog) {
        return new AuditLogResponse(
                auditLog.getId(),
                auditLog.getEntityType(),
                auditLog.getEntityId(),
                auditLog.getEntityNumber(),
                auditLog.getAction(),
                auditLog.getOldValue(),
                auditLog.getNewValue(),
                auditLog.getUserId(),
                auditLog.getUserName(),
                auditLog.getCreatedAt());
    }
}
