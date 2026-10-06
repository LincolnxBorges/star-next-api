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
`notification`, `whatsapp`, `financial`, `ai`, e `shared` (transversais).

- **`financial`** — contas a receber/pagar (`FinancialEntry`). Lançamentos gerados
  automaticamente por eventos: `ContractFinancialListener` (adesão com desconto + 1ª mensalidade na
  conversão da cotação, mesma transação; cotação sem adesão lança só a mensalidade) e `SinistroFinancialListener` (despesa quando
  sinistro vira PAGO). `FinancialOverdueJob` marca `VENCIDO` diariamente (03:30).
- **`ai`** — assistente operacional agêntico sobre **Spring AI 2.0 + Anthropic Claude**
  (`claude-sonnet-5`). Chat SSE (`/ai/chat`), gateado por `ANTHROPIC_API_KEY` (sem chave,
  bean não existe → 404). 11 tools (analíticas READ + operacionais DRAFT que só propõem).
  Toda invocação passa pelo `ToolGateway` (catálogo→RBAC→escopo→cota→auditoria); o LLM
  **nunca** vê identidade/escopo; conversas são efêmeras (memória, TTL 30min).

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
- **Clientes HTTP externos:** injete o **bean** `RestClient.Builder` no construtor. `RestClient.builder()`
  (o estático) **ignora** `spring.http.clients.*` e monta uma fábrica que espera a resposta para
  sempre — foi assim que quatro clientes ficaram sem timeout. O `HttpClientTimeoutArchitectureTest`
  (ArchUnit) quebra se alguém usar o estático.
- **Persistência:** `ddl-auto=validate` — **toda mudança de schema exige nova migration Flyway**
  (`V{N}__descricao.sql`, N sequencial; **próxima após V59** — financeiro entrou em V37, IA em V46,
  a landing de cotação pública em V48–V51, a notificação v2 em V53–V54, o opt-out do associado em
  V55, o `CHECK` do valor fixo da regra em V56, as taxas por tenant em V57, o snapshot delas
  na cotação em V58 e a troca adesão ↔ participação em V59). Confira sempre lendo o diretório, nunca este arquivo.
  `open-in-view=false` (cuidado com LAZY fora de transação).

## Fluxos que valem conhecer

- **FIPE + pricing** (`vehicle/application/service/VehicleLookupService`): placa → PowerCRM →
  WDAPI FIPE → blacklist → categoria → limite FIPE → `PricingRuleService.calculatePricing`
  (**adesão** = valor fixo da regra, `adhesionFee`, nulável = sem adesão; **adesão com desconto** =
  adesão × (1 − desconto do tenant), é o que se cobra na entrada; **participação** = FIPE × taxa de
  participação do tenant, sem desconto, paga pelo associado no sinistro — a cotação guarda só a
  estimativa. Taxas **por tenant** em `tenant_pricing_settings` (V57), via
  `TenantPricingSettingsService.ratesFor` — sem linha, valem os defaults de `PricingDefaults`: 2% de
  participação e 0% de desconto. Cadastro em `GET|PUT /tenants/{t}/pricing-settings`, OWNER/ADMIN,
  tenant-wide). Até a V59 o código tinha adesão e participação **trocadas** — ver
  `docs/plans/2026-10-05-adesao-participacao-correcao-plano.md`.
  **O preço da cotação é decidido no servidor**, em `QuotationService.create` → `resolvePricing`, para
  os três canais: participação e desconto sempre do tenant; com regra, mensalidade/adesão vêm dela;
  sem regra, só OWNER/ADMIN/MANAGER informam `monthlyFee`/`adhesionFee` (fallback manual do painel) e
  SELLER recebe 400. As taxas usadas ficam gravadas na cotação (`participation_rate`/
  `adhesion_discount`, V58; `NULL` em cotações antigas).
- **Round-robin de vendedores** (`seller/.../RoundRobinService`): atribui vendedor na criação da
  cotação (respeita `sellerId` explícito → self-assign → rodízio pelo menos-recente).
- **Notificação persistida** (`notification/`): todo aviso é uma linha em `notifications` (V53) —
  uma **por canal**. `NotificationService` (intenção) → `NotificationOutbox` (**único** escritor da
  tabela; insert, backoff, transições) → `NotificationDispatcher` (resolve contexto do tenant, roteia,
  classifica o erro) → `NotificationRetryJob` (a cada 5 min; reivindica o lote com
  `FOR UPDATE SKIP LOCKED` + lease, porque `fly.toml` mantém 2 máquinas e não há ShedLock). Histórico
  em `GET /tenants/{t}/units/{u}/notifications` (sem `SELLER` — a tabela tem contato de associados de
  toda a unidade e não há `seller_id` para escopar).
  ⚠️ **Regra dos 24h da Meta:** fora da janela de 24h desde a última mensagem do associado, a Cloud API
  **rejeita** texto livre (erro 131047). Por isso o WhatsApp só envia **template HSM aprovado**, mapeado
  por tenant em `tenant_whatsapp_templates` (V54) — aprovação é por WABA. Sem template, a linha vira
  `FALHOU` com o motivo. O mapeamento é cadastrado em
  `GET|PUT|DELETE /tenants/{t}/whatsapp/templates[/{NotificationType}]` (OWNER/ADMIN, tenant-wide):
  `PUT` é **upsert** porque a UNIQUE `(tenant_id, notification_type)` faz do tipo a chave natural e
  não filtra por `active` — com `POST`, trocar um template reprovado daria 409 para sempre. Quando o
  resultado é uma linha ativa, o nome é validado **na WABA** antes de gravar (existe no idioma, está
  `APPROVED`, corpo com exatamente `{{1}}` = nome e `{{2}}` = mensagem — a convenção do
  `TenantWhatsAppSender`); desativar não consulta a Meta. Guia: PARTE 2B do
  `docs/manual_configuracao_whatsapp.md`. **E-mail é o canal garantido; WhatsApp é condicionado à configuração do tenant.**
- **Preferência do associado** (V55): `Customer.notifyEmail`/`notifyWhatsapp`, consultadas pelo
  `NotificationService` antes de enfileirar — **canal desligado não gera linha** (é configuração, não
  falha). Os defaults são assimétricos de propósito: e-mail nasce `true` (**opt-out**), WhatsApp nasce
  `false` (**opt-in**, exigido pela Meta para HSM; `whatsappOptInAt`/`whatsappOptInSource` são a prova).
  O opt-in é capturado na criação do `Customer` — e **só** na criação: `findOrCreateByEmail` ignora o
  campo para associado existente, senão o funil anônimo ligaria o WhatsApp de terceiros. O rodapé do
  e-mail traz "Descadastrar" + header `List-Unsubscribe`, apontando para
  `GET/POST /api/v1/public/notificacoes/descadastrar/{token}` (`@Controller`, página Thymeleaf em
  `templates/public/` — **não existe área do associado** no front). **GET só mostra, POST efetiva**:
  scanner de e-mail corporativo pré-carrega links e descadastraria sozinho. Requer
  `app.notification.public-base-url` (`PUBLIC_BASE_URL`); vazio desliga o link.
- **WhatsApp Flows** (`whatsapp/`, feature atual): cotação self-service. Webhook público valida
  HMAC-SHA256 (appSecret do tenant), resolve Unit→Tenant por `phone_number_id`, dispara Flow.
  Exchange endpoint usa cripto RSA-OAEP + AES-GCM (`WhatsAppFlowsCryptoService`). Sessões com TTL 2h.
  Config por Tenant (`whatsappWabaId/AccessToken/AppSecret/FlowId`) e Unit (`phoneNumberId`, `whatsappEnabled`).
  Guia: `docs/guia_ativacao_local_whatsapp.md`.

## Vocabulário

> O glossário conceitual — o que cada termo **significa**, e qual palavra vale quando duas disputam o
> mesmo conceito — está no `CONTEXT.md` da raiz. A lista abaixo é o mapa **termo → classe**, para
> navegar no código.

- **Star Next** = nome atual da empresa (o pacote/DB `starprotecao`/`star_protecao` é legado de simulação — não renomear).
- **Associado / Protegido** = cliente final (B2C) = entidade `Customer`.
- **Operadora / Associação** = cliente B2B = `Tenant`. **Unit** = filial/unidade regional.
- **Cotação / Contrato / Sinistro** = `Quotation` / `Contract` / `Sinistro`.

## Documentação de apoio

- `docs/plans/` — planos de design dos módulos (multi-tenant, dashboard, notification, audit).
- `docs/specs/` — specs de features (ex. upload genérico).
- `docs/*whatsapp*.md` — configuração e ativação local do WhatsApp Flows.
- `docs/star-protecao-api.postman_collection.json` — coleção Postman da API.

### Landing de cotação pública (em desenvolvimento — branch `feat/landing-cotacao-publica`)

Ler **nesta ordem** antes de tocar no funil público:

1. `docs/plans/2026-08-07-landing-plano-execucao-skills.md` — plano de execução, etapa por etapa,
   com a skill que gera cada uma (a Fase 0 é backend puro).
2. `docs/plans/2026-08-04-landing-cotacao-publica-design.md` — design e decisões travadas.
3. `star-protecao-admin/docs/funil-cotacao-publica.md` — estado atual do código (outro repo).

⚠️ **Desvio deliberado do padrão, não o "corrija".** O `PublicController` é `permitAll`
(`SecurityConfig:65`) e **não tem** `tenantAccessValidator.validateAccess` nem `@PreAuthorize` — não
existe JWT no funil público contra o qual validar. A `star-rest-controller` trata os dois como
invioláveis e a `star-multitenant-review` **vai apontá-los como violação crítica**: é achado esperado,
resolvido como exceção documentada. Adicionar `validateAccess` ali quebra o funil.

Fases 0, 1 e 2 estão **concluídas** (backend); o plano registra o que ficou diferente do previsto e as
pendências. Entidades novas do módulo: `Lead` (contato capturado quando o veículo não pôde ser cotado,
com máquina de estados própria) e os campos `source`/UTM em `Quotation` e `Lead`.

## Agent skills

### Issue tracker

Issues vivem no GitHub Issues do repo `LincolnxBorges/star-next-api`, operadas via CLI `gh`.
See `docs/agents/issue-tracker.md`.

### Triage labels

Vocabulário canônico, sem renomeações: `needs-triage`, `needs-info`, `ready-for-agent`,
`ready-for-human`, `wontfix`. See `docs/agents/triage-labels.md`.

### Domain docs

Single-context: um `CONTEXT.md` na raiz + ADRs em `docs/adr/` (criados sob demanda, não
antecipadamente). See `docs/agents/domain.md`.
