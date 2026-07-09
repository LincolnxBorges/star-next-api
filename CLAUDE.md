# Star Next — `star-protecao-api` (Backend)

API multi-tenant da **Star Next**, plataforma SaaS para empresas de proteção veicular
associativista. Cobre a jornada completa: **cotação → contrato → sinistro**, com auditoria,
painel por unidade e integrações (FIPE, WhatsApp, e-mail, S3).

> Existe um `CLAUDE.md` no diretório-pai (`star-multi-tenant/`) com o contexto de negócio e o
> time de marketing IA. Este arquivo é específico do **backend Java**. A **fonte da verdade é o
> código**, não a documentação externa.

## Stack

- **Spring Boot 4.0.3**, **Java 25** (toolchain), **Gradle** (Kotlin DSL — `build.gradle.kts`)
- **PostgreSQL 17** + **Flyway** (migrations versionadas em `src/main/resources/db/migration`)
- **Spring Security** + JWT (`io.jsonwebtoken:jjwt` 0.12.6, HS256), stateless
- **Thymeleaf** (templates de e-mail) + **Resend** (envio de e-mail)
- **AWS SDK v2 / S3** (storage S3-compatível — configurável via endpoint)
- **SpringDoc/OpenAPI** (Swagger em `/swagger-ui`)
- **Sentry**, **Lombok**, **spring-dotenv** (`.env` carregado no `bootRun`)
- Testes: JUnit + Testcontainers (backend); **Playwright** (E2E de API, em `e2e/`)
- Deploy: **Docker** + **Fly.io** (`fly.toml`, `Dockerfile`, `entrypoint.sh`)

## Comandos

```bash
# Subir o Postgres local (porta 5433)
docker-compose up -d

# Rodar a aplicação (carrega .env automaticamente; profile 'dev')
./gradlew bootRun

# Build / testes unitários (Testcontainers sobe Postgres efêmero)
./gradlew build
./gradlew test

# Rodar UM teste
./gradlew test --tests "br.com.starprotecaoai.starprotecaoapi.<pacote>.<Classe>"

# Health check
curl http://localhost:8080/actuator/health

# E2E de API (Playwright) — por padrão aponta para produção; use API_URL para local
API_URL=http://localhost:8080 npx playwright test
npx playwright test e2e/03-quotation-flow.spec.ts   # uma suite
```

Config por ambiente: `application.properties` (base, profile `dev`), `application-dev.properties`,
`application-prod.properties`. Variáveis em `.env` (veja `.env.example`). Nunca commitar segredos
nem os arquivos `.pem` (chaves RSA do WhatsApp Flows já estão no `.gitignore`).

## Arquitetura — DDD-lite por módulo de domínio

Pacote raiz: `br.com.starprotecaoai.starprotecaoapi`. Cada módulo segue a mesma divisão em camadas:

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

Módulos: `account` (Tenant/Unit/User/roles), `auth`, `customer`, `seller`, `vehicle`,
`pricing`, `blacklist`, `quotation`, `contract`, `sinistro`, `dashboard`, `audit`,
`notification`, `whatsapp`, e `shared` (transversais).

Toda entidade estende `shared/domain/BaseEntity` → `id` (UUID gerado), `createdAt`, `updatedAt`.

## Modelo de domínio

```
Tenant → Unit → Seller / Customer
Customer + Vehicle + Seller → Quotation → Contract → Sinistro
```

- **Tenant** = operadora/associação (cliente B2B). **Unit** = filial/unidade regional.
- **Customer** = associado/protegido (cliente final B2C); soft-delete via `deleted_at`.
- **Vehicle** — dados FIPE do veículo (`fipeValue`, `fipeCode`, categoria).
- **Quotation** — cotação; status `PENDING → APPROVED/REJECTED → CONVERTED`; expira em 7 dias.
- **Contract** — nº `YYYY-NNNN`; status `ACTIVE ↔ SUSPENDED → CANCELLED`; 1:1 com Quotation.
- **Sinistro** (claim) — nº `SIN-YYYY-NNNN`; `ABERTO → EM_ANALISE → APROVADO/NEGADO → PAGO`.

**Enums centrais:** `QuotationStatus`, `ContractStatus`, `SinistroStatus`, `SinistroType`,
`SellerStatus`, `VehicleCategory` (NORMAL/ESPECIAL/UTILITARIO/MOTO), `TenantRole`.

## Regras invioláveis

### 1. Isolamento multi-tenant
- Toda rota de recurso é namespaced: `/api/v1/tenants/{tenantId}/units/{unitId}/...`.
- **Todo handler chama `tenantAccessValidator.validateAccess(tenantId)`** antes de qualquer lógica.
  `PLATFORM_ADMIN` cruza tenants; demais precisam bater com o `tenant_id` do JWT
  (via `TenantContextHolder`, ThreadLocal preenchido pelo `JwtAuthenticationFilter` e limpo em `finally`).
- **Nunca confie em `tenantId`/`unitId` do path sem validar.** O JWT contém a verdade.
- Queries de listagem escopam por unidade com `shared/security/DataScopeSpecs` (JPA Specifications).
  Role `SELLER` é adicionalmente restrita aos próprios registros (`ownedBySeller`).

### 2. Papéis e autorização
- `TenantRole`: `OWNER, ADMIN, MANAGER, SELLER` + sintético `PLATFORM_ADMIN` (flag `User.platformAdmin`).
- Autorização por endpoint com `@PreAuthorize("hasAnyRole(...)")` (`@EnableMethodSecurity`).
- JWT claims: `sub` (userId), `email`, `role`, `platform_admin`, `tenant_id`, `unit_ids`.
- Refresh tokens são opacos, armazenados como **hash SHA-256**, com rotação a cada refresh.

### 3. Segurança / endpoints públicos (`SecurityConfig`)
`permitAll`: `/api/v1/auth/login`, `/auth/refresh`, `/api/v1/tenants/slug/**`, `/tenants/domain/**`,
`/api/v1/tenants/*/files/*`, `/api/v1/public/**` (inclui webhook/exchange WhatsApp), Swagger,
`/actuator/health`. Todo o resto exige autenticação.

## Padrões de código a seguir

- **Controllers** finos: validam acesso, delegam ao service, retornam `ResponseEntity`.
  Injeção via `@RequiredArgsConstructor` (campos `final`). Documentar com `@Tag`/`@Operation`.
- **DTOs** de entrada validados com `@Valid` + Bean Validation. Nunca expor entidades JPA direto.
- **Erros** centralizados em `shared/exception/GlobalExceptionHandler` → sempre `ErrorResponse.of(...)`.
  Padrão de status: `EntityNotFoundException`→404, `IllegalArgumentException`→400 (usado para regras
  de negócio, ex. transição de status inválida), `AccessDeniedException`→403,
  `DataIntegrityViolationException`→409, `ExternalApiException`→502.
- **Transições de status** têm método `validateStatusTransition` no service — mantenha o padrão.
- **Eventos:** mudanças de status publicam `ApplicationEvent` (`QuotationStatusChangedEvent`, etc.).
  Notificações são `@Async` (e-mail Resend + WhatsApp); auditoria é síncrona (`AuditLogListener`).
  Para novo efeito colateral em mudança de status, **prefira um listener** a acoplar no service.
- **Paginação:** `Pageable` + `@PageableDefault(sort = "createdAt", direction = DESC)`.
- **Persistência:** `ddl-auto=validate` — **toda mudança de schema exige nova migration Flyway**
  (`V{N}__descricao.sql`, N sequencial; próxima após V36). `open-in-view=false` (cuidado com LAZY
  fora de transação).

## Fluxos que valem conhecer

- **FIPE + pricing** (`vehicle/application/service/VehicleLookupService`): placa → PowerCRM →
  WDAPI FIPE → blacklist → categoria → limite FIPE → `PricingRuleService.calculatePricing`
  (adesão 2%, desconto 20% — hardcoded em `PricingDefaults`, ponto de extensão por tenant).
- **Round-robin de vendedores** (`seller/.../RoundRobinService`): atribui vendedor na criação da
  cotação (respeita `sellerId` explícito → self-assign → rodízio pelo menos-recente).
- **WhatsApp Flows** (`whatsapp/`, feature atual): cotação self-service. Webhook público valida
  HMAC-SHA256 (appSecret do tenant), resolve Unit→Tenant por `phone_number_id`, dispara Flow.
  Exchange endpoint usa cripto RSA-OAEP + AES-GCM (`WhatsAppFlowsCryptoService`). Sessões com TTL 2h.
  Config por Tenant (`whatsappWabaId/AccessToken/AppSecret/FlowId`) e Unit (`phoneNumberId`, `whatsappEnabled`).
  Guia: `docs/guia_ativacao_local_whatsapp.md`.

## Vocabulário

- **Star Next** = nome atual da empresa (o pacote/DB `starprotecao`/`star_protecao` é legado de simulação — não renomear).
- **Associado / Protegido** = cliente final (B2C) = entidade `Customer`.
- **Operadora / Associação** = cliente B2B = `Tenant`. **Unit** = filial/unidade regional.
- **Cotação / Contrato / Sinistro** = `Quotation` / `Contract` / `Sinistro`.

## Documentação de apoio

- `docs/plans/` — planos de design dos módulos (multi-tenant, dashboard, notification, audit).
- `docs/specs/` — specs de features (ex. upload genérico).
- `docs/*whatsapp*.md` — configuração e ativação local do WhatsApp Flows.
- `docs/star-protecao-api.postman_collection.json` — coleção Postman da API.
