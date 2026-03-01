# Dashboard / Relatórios - Design

## Objetivo

Fornecer endpoints REST com métricas agregadas para um frontend SPA montar dashboards com KPIs gerais e performance de vendas.

## Escopo da primeira versão

- **Visão geral**: contratos ativos, cotações pendentes, sinistros abertos, total de clientes
- **Cotações**: total por status no período, taxa de conversão
- **Sinistros**: contagem por status (estado atual)
- **Performance de vendedores**: cotações atribuídas/convertidas, meta vs. realizado

## Decisões

| Decisão | Escolha | Motivo |
|---------|---------|--------|
| Público-alvo | Frontend SPA | Endpoints JSON, frontend monta gráficos |
| Filtro temporal | Mês corrente (padrão) | Parâmetros `month`/`year` opcionais |
| Escopo | Consolidado + por unidade | OWNER/ADMIN vêem tudo; MANAGER/SELLER vêem sua unidade |
| Abordagem técnica | Queries JPQL diretas | Simples, sem dependências, dados em tempo real |

## Endpoint

```
GET /api/v1/tenants/{tenantId}/dashboard?month=3&year=2026&unitId={optional}
```

### Controle de acesso

- `@PreAuthorize("hasAnyRole('OWNER', 'ADMIN', 'MANAGER', 'SELLER')")`
- Sem `unitId`: OWNER/ADMIN vêem consolidado; MANAGER/SELLER filtrado pelas unidades do JWT
- Com `unitId`: filtra por unidade específica

### Resposta

```json
{
  "period": { "month": 3, "year": 2026 },
  "overview": {
    "activeContracts": 45,
    "pendingQuotations": 12,
    "openSinistros": 3,
    "totalCustomers": 120
  },
  "quotations": {
    "total": 30,
    "byStatus": {
      "PENDING": 12, "APPROVED": 5, "REJECTED": 3,
      "EXPIRED": 2, "CONVERTED": 8
    },
    "conversionRate": 26.67
  },
  "sinistros": {
    "open": 3,
    "byStatus": {
      "ABERTO": 1, "EM_ANALISE": 1, "APROVADO": 1,
      "NEGADO": 0, "PAGO": 0
    }
  },
  "sellers": [
    {
      "sellerId": "uuid",
      "sellerName": "João",
      "quotationsAssigned": 10,
      "quotationsConverted": 4,
      "conversionRate": 40.0,
      "goalTarget": 8,
      "goalAchieved": 4,
      "goalProgress": 50.0
    }
  ]
}
```

### Semântica dos blocos

- `overview`: KPIs do estado atual (não filtrados por mês)
- `quotations`, `sinistros`, `sellers`: filtrados pelo mês/ano selecionado

## Arquitetura

```
dashboard/
├── api/
│   └── DashboardController.java
├── application/
│   ├── dto/
│   │   ├── DashboardResponse.java
│   │   ├── OverviewStats.java
│   │   ├── QuotationStats.java
│   │   ├── SinistroStats.java
│   │   └── SellerPerformance.java
│   └── service/
│       └── DashboardService.java
```

### Queries

Métodos de contagem adicionados nos repositórios existentes:

- **ContractRepository**: `countByTenantIdAndStatus()`, `countByUnitIdAndStatus()`
- **QuotationRepository**: `countByUnitIdAndStatusAndCreatedAtBetween()`, `countByTenantIdAndStatusAndCreatedAtBetween()`
- **SinistroRepository**: `countByTenantIdAndStatus()`, `countByUnitIdAndStatus()`
- **CustomerRepository**: `countByTenantId()`, `countByUnitId()`
- **SellerGoalRepository**: `findBySellerIdAndMonthAndYear()` (já existe)

### Fluxo

1. Controller recebe `tenantId`, `month`, `year`, `unitId` (opcional)
2. `TenantAccessValidator.validateAccess(tenantId)`
3. `DashboardService` determina escopo (tenant vs. unidade)
4. Executa queries de agregação
5. Monta e retorna `DashboardResponse`
