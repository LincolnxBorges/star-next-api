# Auditoria / Log - Design

## Objetivo

Registrar mudanças de status em sinistros, contratos e cotações, identificando quem fez a alteração e quando. Disponibilizar consulta via endpoint REST para OWNER e ADMIN.

## Escopo

- Apenas mudanças de status (não CRUD genérico)
- Entidades auditadas: Sinistro, Contrato, Cotação
- Endpoint de consulta paginado com filtros

## Decisões

| Decisão | Escolha | Motivo |
|---------|---------|--------|
| Ações auditadas | Só mudanças de status | Mínimo viável, cobre o mais importante |
| Consulta | Endpoint REST | Frontend pode exibir timeline de ações |
| Acesso | OWNER e ADMIN | Apenas gestores vêem o histórico |
| Abordagem técnica | Spring Events + tabela | Reutiliza eventos existentes, baixo acoplamento |

## Modelo de dados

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

## Eventos

- `SinistroStatusChangedEvent` — já existe, publicado pelo SinistroService
- `ContractStatusChangedEvent` — já existe, publicado pelo ContractService
- `QuotationStatusChangedEvent` — **novo**, mesmo padrão dos anteriores

## Endpoint

```
GET /api/v1/tenants/{tenantId}/audit-logs
```

### Filtros (query params, todos opcionais)

- `entityType` — SINISTRO, CONTRACT, QUOTATION
- `entityId` — UUID da entidade específica
- `userId` — UUID do usuário que fez a ação
- `startDate`, `endDate` — período (OffsetDateTime)

### Paginação

`page`, `size`, `sort=createdAt,desc` (padrão)

### Acesso

`@PreAuthorize("hasAnyRole('OWNER', 'ADMIN')")`

### Resposta

```json
{
  "content": [
    {
      "id": "uuid",
      "entityType": "SINISTRO",
      "entityId": "uuid",
      "entityNumber": "SIN-2026-0003",
      "action": "STATUS_CHANGED",
      "oldValue": "ABERTO",
      "newValue": "EM_ANALISE",
      "userId": "uuid",
      "userName": "Maria Vendedora",
      "createdAt": "2026-03-01T15:31:47Z"
    }
  ]
}
```

## Arquitetura

```
audit/
├── api/
│   └── AuditLogController.java
├── application/
│   ├── dto/
│   │   └── AuditLogResponse.java
│   ├── listener/
│   │   └── AuditLogListener.java
│   └── service/
│       └── AuditLogService.java
└── domain/
    ├── entity/
    │   └── AuditLog.java
    ├── enums/
    │   └── AuditEntityType.java
    └── repository/
        └── AuditLogRepository.java
```

### Fluxo

1. Service publica evento de mudança de status
2. `AuditLogListener` ouve o evento, extrai dados, pega userId do SecurityContextHolder
3. `AuditLogService.log()` persiste o AuditLog
4. `AuditLogController` expõe consulta paginada com filtros
