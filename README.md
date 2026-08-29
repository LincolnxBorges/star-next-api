# Star Next — API (`star-next-api`)

API **multi-tenant** da **Star Next**, plataforma SaaS para empresas de proteção veicular
associativista. Cobre a jornada completa do negócio — **cotação → contrato → sinistro** — com
auditoria, painel por unidade, controle financeiro e integrações (FIPE, WhatsApp, e-mail, S3).

> Backend Java/Spring Boot. O código é a **fonte da verdade** — este README é o mapa de entrada.

---

## Sumário

- [Stack](#stack)
- [Arquitetura](#arquitetura)
- [Modelo de domínio](#modelo-de-domínio)
- [Multi-tenancy e segurança](#multi-tenancy-e-segurança)
- [Como rodar localmente](#como-rodar-localmente)
- [Variáveis de ambiente](#variáveis-de-ambiente)
- [API](#api)
- [Testes](#testes)
- [Migrations de banco](#migrations-de-banco)
- [Deploy](#deploy)
- [Estrutura de pastas](#estrutura-de-pastas)

---

## Stack

| Camada | Tecnologia |
|---|---|
| Linguagem / Runtime | **Java 25** (toolchain) |
| Framework | **Spring Boot 4.0.3** (Web MVC, Data JPA, Security, Validation) |
| Build | **Gradle** (Kotlin DSL — `build.gradle.kts`) |
| Banco | **PostgreSQL 17** + **Flyway** (migrations versionadas) |
| Auth | **Spring Security** + **JWT** (`jjwt` 0.12.6, HS256), stateless |
| E-mail | **Thymeleaf** (templates) + **Resend** |
| Storage | **AWS SDK v2 / S3** (S3-compatível, endpoint configurável) |
| Docs API | **SpringDoc / OpenAPI** (Swagger UI) |
| Observabilidade | **Sentry** |
| Utilitários | **Lombok**, **spring-dotenv** |
| Testes | **JUnit** + **Testcontainers** (unit/integração); **Playwright** (E2E de API) |
| Deploy | **Docker** + **Fly.io** |

---

## Arquitetura

**DDD-lite por módulo de domínio.** Pacote raiz: `br.com.starprotecaoai.starprotecaoapi`.
Cada módulo segue a mesma divisão em camadas:

```
<modulo>/
├── api/              ← @RestController (endpoints REST)
├── application/      ← services, DTOs (request/response), listeners de evento
│   ├── service/
│   └── dto/
├── domain/           ← @Entity, enums, events, repository interfaces
│   ├── entity/
│   ├── enums/
│   ├── event/
│   └── repository/
└── infrastructure/   ← clients de APIs externas, config, adapters
```

**Módulos:** `account` (Tenant/Unit/User/roles), `auth`, `customer`, `seller`, `vehicle`,
`pricing`, `blacklist`, `quotation`, `contract`, `sinistro`, `financial`, `dashboard`, `audit`,
`notification`, `whatsapp`, e `shared` (transversais).

Toda entidade estende `shared/domain/BaseEntity` → `id` (UUID gerado), `createdAt`, `updatedAt`.

**Eventos de domínio:** mudanças de status publicam um `ApplicationEvent`
(`QuotationStatusChangedEvent`, etc.). Notificações (e-mail Resend + WhatsApp) são `@Async`;
a auditoria é síncrona (`AuditLogListener`). Novo efeito colateral em mudança de status →
**prefira um listener** a acoplar no service.

---

## Modelo de domínio

```
Tenant → Unit → Seller / Customer
Customer + Vehicle + Seller → Quotation → Contract → Sinistro
```

- **Tenant** — operadora/associação (cliente B2B).
- **Unit** — filial/unidade regional.
- **Customer** — associado/protegido (cliente final B2C); soft-delete via `deleted_at`.
- **Vehicle** — dados FIPE do veículo (`fipeValue`, `fipeCode`, categoria).
- **Quotation** — cotação; `PENDING → APPROVED/REJECTED → CONVERTED`; expira em 7 dias.
- **Contract** — nº `YYYY-NNNN`; `ACTIVE ↔ SUSPENDED → CANCELLED`; 1:1 com Quotation.
- **Sinistro** — nº `SIN-YYYY-NNNN`; `ABERTO → EM_ANALISE → APROVADO/NEGADO → PAGO`.

**Enums centrais:** `QuotationStatus`, `ContractStatus`, `SinistroStatus`, `SinistroType`,
`SellerStatus`, `VehicleCategory` (NORMAL/ESPECIAL/UTILITARIO/MOTO), `TenantRole`.

---

## Multi-tenancy e segurança

O isolamento entre tenants é **inviolável** e vale para toda rota de recurso:

1. **Rotas namespaced:** `/api/v1/tenants/{tenantId}/units/{unitId}/...`.
2. **Validação de acesso:** todo handler chama `tenantAccessValidator.validateAccess(tenantId)`
   antes de qualquer lógica. `PLATFORM_ADMIN` cruza tenants; os demais precisam bater com o
   `tenant_id` do JWT (`TenantContextHolder`, ThreadLocal preenchido pelo `JwtAuthenticationFilter`).
3. **Nunca confie no `tenantId`/`unitId` do path** sem validar — o JWT contém a verdade.
4. **Escopo de dados:** listagens usam `shared/security/DataScopeSpecs` (JPA Specifications).
   A role `SELLER` é adicionalmente restrita aos próprios registros (`ownedBySeller`).

**Papéis (`TenantRole`):** `OWNER, ADMIN, MANAGER, SELLER` + sintético `PLATFORM_ADMIN`
(flag `User.platformAdmin`). Autorização por endpoint com `@PreAuthorize("hasAnyRole(...)")`.

**JWT claims:** `sub` (userId), `email`, `role`, `platform_admin`, `tenant_id`, `unit_ids`.
Refresh tokens são opacos, guardados como **hash SHA-256**, com rotação a cada refresh.

**Endpoints públicos** (`permitAll` em `SecurityConfig`): `/api/v1/auth/login`,
`/auth/refresh`, `/api/v1/tenants/slug/**`, `/tenants/domain/**`, `/api/v1/tenants/*/files/*`,
`/api/v1/public/**` (inclui webhook/exchange WhatsApp), Swagger e `/actuator/health`.

---

## Como rodar localmente

**Pré-requisitos:** JDK 25, Docker (para o Postgres) e um arquivo `.env` (veja abaixo).

```bash
# 1. Subir o Postgres local (porta 5433)
docker-compose up -d

# 2. Copiar e preencher as variáveis de ambiente
cp .env.example .env      # edite os valores

# 3. Rodar a aplicação (profile 'dev'; carrega o .env automaticamente)
./gradlew bootRun

# 4. Health check
curl http://localhost:8080/actuator/health
```

A aplicação sobe em **`http://localhost:8080`**. Swagger UI em **`/swagger-ui`**.

Config por ambiente: `application.properties` (base, profile `dev`),
`application-dev.properties`, `application-prod.properties`.

---

## Variáveis de ambiente

Definidas em `.env` (veja `.env.example`). Principais grupos:

| Grupo | Variáveis |
|---|---|
| **Banco** | `DATABASE_URL`, `DATABASE_USERNAME`, `DATABASE_PASSWORD` |
| **JWT** | `JWT_SECRET` (mín. 32 chars), `JWT_ACCESS_TOKEN_EXPIRATION`, `JWT_REFRESH_TOKEN_EXPIRATION` |
| **APIs externas** | `POWERCRM_API_KEY`, `WDAPI_TOKEN` (FIPE) |
| **Storage S3** | `AWS_S3_BUCKET`, `AWS_REGION`, `AWS_ACCESS_KEY_ID`, `AWS_SECRET_ACCESS_KEY`, `AWS_ENDPOINT_URL_S3` |
| **E-mail** | `RESEND_API_KEY`, `NOTIFICATION_FROM_EMAIL`, `NOTIFICATION_FROM_NAME` |
| **Notificação** | `NOTIFICATION_RETRY_*` (reentrega), `NOTIFICATION_FINANCIAL_CRON`, `NOTIFICATION_DUE_REMINDER_DAYS_BEFORE` |
| **WhatsApp** | `WHATSAPP_FLOWS_RSA_PRIVATE_KEY`, `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` — as credenciais de **envio** (`phoneNumberId`, `accessToken`, `appSecret`, `flowId`) são **por tenant/unit, no banco**, não em variável de ambiente |

> ⚠️ **Nunca commitar segredos** nem os arquivos `.pem` (chaves RSA do WhatsApp Flows — já no `.gitignore`).

---

## API

Base: `/api/v1`. Autenticação via **Bearer JWT** (exceto rotas públicas).

### Autenticação

```bash
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email":"user@example.com","password":"...","tenantId":"<uuid-opcional>"}'
```

Outros: `POST /api/v1/auth/refresh`, `POST /api/v1/auth/logout`.

### Principais grupos de rotas

| Recurso | Rota base |
|---|---|
| Tenants (público por slug/domínio) | `/api/v1/tenants` |
| Admin de tenants (PLATFORM_ADMIN) | `/api/v1/admin/tenants` |
| Usuários & unidades do usuário | `/api/v1/tenants/{tenantId}/users` |
| Unidades | `/api/v1/tenants/{tenantId}/units` |
| Vendedores & metas | `/api/v1/tenants/{tenantId}/sellers` |
| Dashboard | `/api/v1/tenants/{tenantId}/dashboard` |
| Auditoria | `/api/v1/tenants/{tenantId}/audit-logs` |
| Uploads / arquivos | `/api/v1/tenants/{tenantId}/files` |
| Clientes & interações | `/api/v1/tenants/{tenantId}/units/{unitId}/customers` |
| Veículos | `/api/v1/tenants/{tenantId}/units/{unitId}/vehicles` |
| Cotações | `/api/v1/tenants/{tenantId}/units/{unitId}/quotations` |
| Contratos | `/api/v1/tenants/{tenantId}/units/{unitId}/contracts` |
| Sinistros | `/api/v1/tenants/{tenantId}/units/{unitId}/sinistros` |
| Financeiro | `/api/v1/tenants/{tenantId}/units/{unitId}/financial-entries` |
| Regras de preço | `/api/v1/tenants/{tenantId}/units/{unitId}/pricing-rules` |
| Blacklist | `/api/v1/tenants/{tenantId}/units/{unitId}/blacklist` |
| Round-robin de vendedores | `/api/v1/tenants/{tenantId}/units/{unitId}/round-robin` |
| Webhooks públicos / WhatsApp | `/api/v1/public`, `/api/v1/public/whatsapp` |
| CEP | `/api/v1/cep` |

> Referência completa: **Swagger UI** (`/swagger-ui`) e a coleção Postman em
> `docs/star-protecao-api.postman_collection.json`.

### Padrão de erros

Centralizado em `shared/exception/GlobalExceptionHandler` (sempre `ErrorResponse.of(...)`):

| Exceção | HTTP |
|---|---|
| `EntityNotFoundException` | 404 |
| `IllegalArgumentException` (regras de negócio) | 400 |
| `AccessDeniedException` | 403 |
| `DataIntegrityViolationException` | 409 |
| `ExternalApiException` | 502 |

---

## Fluxos que valem conhecer

- **FIPE + pricing** (`vehicle/.../VehicleLookupService`): placa → PowerCRM → WDAPI FIPE →
  blacklist → categoria → limite FIPE → `PricingRuleService.calculatePricing`
  (adesão 2%, desconto 20% — em `PricingDefaults`, ponto de extensão por tenant).
- **Round-robin de vendedores** (`seller/.../RoundRobinService`): atribui vendedor ao criar a
  cotação (`sellerId` explícito → self-assign → rodízio pelo menos-recente).
- **WhatsApp Flows** (`whatsapp/`): cotação self-service. Webhook público valida HMAC-SHA256
  (appSecret do tenant), resolve Unit→Tenant por `phone_number_id`, dispara Flow. Exchange usa
  RSA-OAEP + AES-GCM. Sessões com TTL 2h. Guia: `docs/guia_ativacao_local_whatsapp.md`.

---

## Testes

```bash
# Build + testes unitários/integração (Testcontainers sobe um Postgres efêmero)
./gradlew build
./gradlew test

# Rodar UM teste
./gradlew test --tests "br.com.starprotecaoai.starprotecaoapi.<pacote>.<Classe>"
```

**E2E de API (Playwright)** — em `e2e/` (por padrão aponta para produção; use `API_URL` p/ local):

```bash
API_URL=http://localhost:8080 npx playwright test
npx playwright test e2e/03-quotation-flow.spec.ts   # uma suite
```

---

## Migrations de banco

`ddl-auto=validate` — **toda mudança de schema exige uma nova migration Flyway**.

- Local: `src/main/resources/db/migration`
- Padrão: `V{N}__descricao.sql`, com `N` sequencial (próxima após a última existente).
- `open-in-view=false` — cuidado com acesso LAZY fora de transação.

---

## Deploy

**Docker + Fly.io.** Artefatos na raiz: `Dockerfile`, `fly.toml`, `entrypoint.sh`.

```bash
fly deploy
```

O profile de produção usa `application-prod.properties`; variáveis sensíveis vão como
secrets do Fly (`fly secrets set ...`), nunca no repositório.

---

## Estrutura de pastas

```
star-next-api/
├── src/main/java/br/com/starprotecaoai/starprotecaoapi/   ← código-fonte (módulos de domínio)
├── src/main/resources/
│   ├── db/migration/                                       ← migrations Flyway (V{N}__*.sql)
│   └── application*.properties                             ← config por ambiente
├── src/test/                                               ← testes JUnit + Testcontainers
├── e2e/                                                    ← testes E2E de API (Playwright)
├── docs/                                                   ← planos, specs, Postman, guias WhatsApp
├── build.gradle.kts / settings.gradle.kts                 ← build Gradle (Kotlin DSL)
├── docker-compose.yml                                      ← Postgres local (porta 5433)
├── Dockerfile / fly.toml / entrypoint.sh                  ← deploy
└── CLAUDE.md                                               ← contexto para o Claude Code
```

---

## Licença

Proprietário — Star Next. Uso interno.
