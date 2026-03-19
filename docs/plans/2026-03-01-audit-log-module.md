# Audit Log Module Implementation Plan

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Registrar mudanças de status em sinistros, contratos e cotações, com consulta REST paginada para OWNER/ADMIN.

**Architecture:** Spring Events + tabela `audit_logs`. Listener ouve os 3 eventos de status change, persiste via `AuditLogService`, endpoint REST paginado com filtros. O `QuotationService` precisa de um novo evento (`QuotationStatusChangedEvent`).

**Tech Stack:** Spring Boot 4.0.3, Spring Data JPA, Spring Events, Flyway

---

### Task 1: Flyway Migration — tabela audit_logs

**Files:**
- Create: `src/main/resources/db/migration/V28__create_audit_logs_table.sql`

**Step 1: Criar a migration**

```sql
CREATE TABLE audit_logs (
    id              UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id       UUID NOT NULL REFERENCES tenants(id),
    entity_type     VARCHAR(50) NOT NULL,
    entity_id       UUID NOT NULL,
    entity_number   VARCHAR(20),
    action          VARCHAR(50) NOT NULL,
    old_value       VARCHAR(50),
    new_value       VARCHAR(50),
    user_id         UUID NOT NULL REFERENCES users(id),
    user_name       VARCHAR(255),
    created_at      TIMESTAMPTZ NOT NULL DEFAULT now()
);

CREATE INDEX idx_audit_logs_tenant_entity ON audit_logs(tenant_id, entity_type);
CREATE INDEX idx_audit_logs_entity_id ON audit_logs(entity_id);
CREATE INDEX idx_audit_logs_created_at ON audit_logs(created_at);
```

**Step 2: Compilar para validar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/resources/db/migration/V28__create_audit_logs_table.sql
git commit -m "feat(audit): add V28 migration for audit_logs table"
```

---

### Task 2: Domain — AuditEntityType enum, AuditLog entity, AuditLogRepository

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/domain/enums/AuditEntityType.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/domain/entity/AuditLog.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/domain/repository/AuditLogRepository.java`

**Step 1: Criar AuditEntityType enum**

```java
package br.com.starprotecaoai.starprotecaoapi.audit.domain.enums;

public enum AuditEntityType {
    SINISTRO,
    CONTRACT,
    QUOTATION
}
```

**Step 2: Criar AuditLog entity**

```java
package br.com.starprotecaoai.starprotecaoapi.audit.domain.entity;

import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import jakarta.persistence.*;
import lombok.*;
import org.hibernate.annotations.CreationTimestamp;

import java.time.OffsetDateTime;
import java.util.UUID;

@Entity
@Table(name = "audit_logs")
@Getter @Setter
@NoArgsConstructor
@AllArgsConstructor
@Builder
public class AuditLog {

    @Id
    @GeneratedValue(strategy = GenerationType.UUID)
    @Column(updatable = false, nullable = false)
    private UUID id;

    @Column(name = "tenant_id", nullable = false)
    private UUID tenantId;

    @Enumerated(EnumType.STRING)
    @Column(name = "entity_type", nullable = false, length = 50)
    private AuditEntityType entityType;

    @Column(name = "entity_id", nullable = false)
    private UUID entityId;

    @Column(name = "entity_number", length = 20)
    private String entityNumber;

    @Column(nullable = false, length = 50)
    private String action;

    @Column(name = "old_value", length = 50)
    private String oldValue;

    @Column(name = "new_value", length = 50)
    private String newValue;

    @Column(name = "user_id", nullable = false)
    private UUID userId;

    @Column(name = "user_name")
    private String userName;

    @CreationTimestamp
    @Column(name = "created_at", nullable = false, updatable = false)
    private OffsetDateTime createdAt;
}
```

**Step 3: Criar AuditLogRepository**

```java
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
```

**Step 4: Compilar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/
git commit -m "feat(audit): add AuditEntityType, AuditLog entity and repository"
```

---

### Task 3: QuotationStatusChangedEvent — criar evento e publicar no QuotationService

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/event/QuotationStatusChangedEvent.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/application/service/QuotationService.java`

**Step 1: Criar QuotationStatusChangedEvent**

Mesmo padrão dos eventos existentes (`SinistroStatusChangedEvent`, `ContractStatusChangedEvent`):

```java
package br.com.starprotecaoai.starprotecaoapi.quotation.domain.event;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

import java.util.UUID;

public record QuotationStatusChangedEvent(
        UUID quotationId,
        String quotationNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        QuotationStatus oldStatus,
        QuotationStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
```

**Step 2: Modificar QuotationService — adicionar ApplicationEventPublisher**

No `QuotationService.java`, adicionar o import e o campo:

```java
// Adicionar import:
import org.springframework.context.ApplicationEventPublisher;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;

// Adicionar campo (após a linha 56, junto com os outros campos):
private final ApplicationEventPublisher eventPublisher;
```

**Step 3: Modificar QuotationService.updateStatus() — publicar evento**

No método `updateStatus()` (linhas 143-164), adicionar a publicação do evento **após** o save e **antes** do return.

Código atual (linha 156-163):
```java
        quotation.setStatus(request.status());
        quotation = quotationRepository.save(quotation);

        if (request.status() == QuotationStatus.CONVERTED) {
            contractService.createFromQuotation(quotation);
        }

        return toResponse(quotation);
```

Substituir por:
```java
        QuotationStatus oldStatus = quotation.getStatus();
        quotation.setStatus(request.status());
        quotation = quotationRepository.save(quotation);

        eventPublisher.publishEvent(new QuotationStatusChangedEvent(
                quotation.getId(),
                null, // quotation não tem number
                quotation.getCustomer().getId(),
                quotation.getCustomer().getName(),
                quotation.getCustomer().getEmail(),
                quotation.getCustomer().getPhone(),
                oldStatus,
                request.status(),
                quotation.getTenant().getId(),
                quotation.getUnit().getId()));

        if (request.status() == QuotationStatus.CONVERTED) {
            contractService.createFromQuotation(quotation);
        }

        return toResponse(quotation);
```

**Nota:** A variável `oldStatus` deve ser capturada **antes** de `quotation.setStatus(request.status())`.

**Step 4: Compilar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 5: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/domain/event/QuotationStatusChangedEvent.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/quotation/application/service/QuotationService.java
git commit -m "feat(audit): add QuotationStatusChangedEvent and publish in QuotationService"
```

---

### Task 4: AuditLogService — persistir logs de auditoria

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/application/service/AuditLogService.java`

**Step 1: Criar AuditLogService**

```java
package br.com.starprotecaoai.starprotecaoapi.audit.application.service;

import br.com.starprotecaoai.starprotecaoapi.audit.application.dto.AuditLogResponse;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.entity.AuditLog;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.repository.AuditLogRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;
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
        return auditLogRepository.findByFilters(tenantId, entityType, entityId, userId, startDate, endDate, pageable)
                .map(this::toResponse);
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
```

**Step 2: Criar AuditLogResponse DTO**

```java
package br.com.starprotecaoai.starprotecaoapi.audit.application.dto;

import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;

import java.time.OffsetDateTime;
import java.util.UUID;

public record AuditLogResponse(
        UUID id,
        AuditEntityType entityType,
        UUID entityId,
        String entityNumber,
        String action,
        String oldValue,
        String newValue,
        UUID userId,
        String userName,
        OffsetDateTime createdAt
) {}
```

**Step 3: Compilar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/application/
git commit -m "feat(audit): add AuditLogService and AuditLogResponse DTO"
```

---

### Task 5: AuditLogListener — ouvir eventos e registrar auditoria

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/application/listener/AuditLogListener.java`

**Step 1: Criar AuditLogListener**

O listener usa `SecurityContextHolder` para pegar o userId/userName do usuário logado. Ouve os 3 eventos de status change.

```java
package br.com.starprotecaoai.starprotecaoapi.audit.application.listener;

import br.com.starprotecaoai.starprotecaoapi.audit.application.service.AuditLogService;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.shared.security.UserPrincipal;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.stereotype.Component;

import java.util.UUID;

@Slf4j
@Component
@RequiredArgsConstructor
public class AuditLogListener {

    private final AuditLogService auditLogService;

    @EventListener
    public void onSinistroStatusChanged(SinistroStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.SINISTRO,
                event.sinistroId(),
                event.claimNumber(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onContractStatusChanged(ContractStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.CONTRACT,
                event.contractId(),
                event.contractNumber(),
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    @EventListener
    public void onQuotationStatusChanged(QuotationStatusChangedEvent event) {
        UUID userId = getCurrentUserId();
        String userName = getCurrentUserName();

        auditLogService.log(
                event.tenantId(),
                AuditEntityType.QUOTATION,
                event.quotationId(),
                null,
                "STATUS_CHANGED",
                event.oldStatus().name(),
                event.newStatus().name(),
                userId,
                userName);
    }

    private UUID getCurrentUserId() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
            return principal.getId();
        }
        return null;
    }

    private String getCurrentUserName() {
        Authentication auth = SecurityContextHolder.getContext().getAuthentication();
        if (auth != null && auth.getPrincipal() instanceof UserPrincipal principal) {
            return principal.getName();
        }
        return "SYSTEM";
    }
}
```

**Nota:** Os listeners de audit NÃO são `@Async` — diferente dos listeners de notificação. Isso garante que o log de auditoria é persistido na mesma transação da mudança de status.

**Step 2: Compilar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/application/listener/AuditLogListener.java
git commit -m "feat(audit): add AuditLogListener for sinistro, contract and quotation events"
```

---

### Task 6: AuditLogController — endpoint REST com filtros e paginação

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/api/AuditLogController.java`

**Step 1: Criar AuditLogController**

Padrão igual ao `DashboardController` — usa `TenantAccessValidator`, `@PreAuthorize`.

```java
package br.com.starprotecaoai.starprotecaoapi.audit.api;

import br.com.starprotecaoai.starprotecaoapi.audit.application.dto.AuditLogResponse;
import br.com.starprotecaoai.starprotecaoapi.audit.application.service.AuditLogService;
import br.com.starprotecaoai.starprotecaoapi.audit.domain.enums.AuditEntityType;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.data.web.PageableDefault;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

import java.time.OffsetDateTime;
import java.util.UUID;

@RestController
@RequestMapping("/api/v1/tenants/{tenantId}/audit-logs")
@RequiredArgsConstructor
public class AuditLogController {

    private final AuditLogService auditLogService;
    private final TenantAccessValidator tenantAccessValidator;

    @GetMapping
    @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")
    public ResponseEntity<Page<AuditLogResponse>> getAuditLogs(
            @PathVariable UUID tenantId,
            @RequestParam(required = false) AuditEntityType entityType,
            @RequestParam(required = false) UUID entityId,
            @RequestParam(required = false) UUID userId,
            @RequestParam(required = false) OffsetDateTime startDate,
            @RequestParam(required = false) OffsetDateTime endDate,
            @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) Pageable pageable) {

        tenantAccessValidator.validateAccess(tenantId);

        Page<AuditLogResponse> response = auditLogService.findByFilters(
                tenantId, entityType, entityId, userId, startDate, endDate, pageable);

        return ResponseEntity.ok(response);
    }
}
```

**Step 2: Compilar**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 3: Executar testes**

Run: `./gradlew test`
Expected: contextLoads PASS

**Step 4: Commit**

```bash
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/audit/api/AuditLogController.java
git commit -m "feat(audit): add AuditLogController with paginated query endpoint"
```

---

### Task 7: Teste manual com curl

**Step 1: Iniciar a aplicação**

Run: `./gradlew bootRun`
Expected: Aplicação sobe sem erros, migration V28 executada

**Step 2: Login como OWNER**

```bash
cat > /tmp/login.json << 'EOF'
{"email":"owner@starprotecao.com.br","password":"Test123!"}
EOF

curl -s -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d @/tmp/login.json | jq .accessToken -r
```

**Step 3: Mudar status de um sinistro (gera evento → audit log)**

```bash
TOKEN=<token do step 2>
TENANT=b0000000-0000-0000-0000-000000000001
UNIT=d0000000-0000-0000-0000-000000000001

# Criar sinistro ou usar existente e mudar status
curl -s -X PATCH "http://localhost:8080/api/v1/tenants/$TENANT/units/$UNIT/sinistros/<sinistroId>/status" \
  -H "Authorization: Bearer $TOKEN" \
  -H "Content-Type: application/json" \
  -d '{"status":"EM_ANALISE"}' | jq .
```

**Step 4: Consultar audit logs**

```bash
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/audit-logs" \
  -H "Authorization: Bearer $TOKEN" | jq .
```

Expected: Retorna página com o registro de auditoria da mudança de status.

**Step 5: Testar filtros**

```bash
# Filtrar por tipo de entidade
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/audit-logs?entityType=SINISTRO" \
  -H "Authorization: Bearer $TOKEN" | jq .

# Filtrar por entidade específica
curl -s "http://localhost:8080/api/v1/tenants/$TENANT/audit-logs?entityId=<sinistroId>" \
  -H "Authorization: Bearer $TOKEN" | jq .
```

Expected: Filtros funcionando corretamente.
