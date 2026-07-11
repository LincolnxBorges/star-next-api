# Auditoria completa do backend — Star Next (`star-protecao-api`)

> **Varredura read-only** gerada por workflow multi-agente (1 auditor Fable 5 por módulo → verificação adversarial por achado → síntese). Data: 2026-07-08. Branch: `feature/backend-codegen-skills`. **Nenhum arquivo foi alterado — isto é análise.**

**113 achados confirmados** · 🔴 11 P0 · 🟠 28 P1 · 🟡 74 P2 · 2 rejeitados como falso-positivo · 17 módulos · 133 agentes · ~2,3M tokens.

> ### ✅ Status de correção  —  **113 de 113 resolvidos (100%)** · 🔴 **11/11 P0** · 🟠 **28/28 P1** · 🟡 **74/74 P2**
> **As 6 correções de causa-raiz sistêmicas estão TODAS completas.** O que resta são achados avulsos P1/P2 de impacto isolado.
> - **Fix #1 — `validateUnitAccess`** (PR #1): 8 P0 + 2 P1 (IDOR de `unitId`).
> - **Fix #2 — bean `RoleHierarchy`** (PR #3): 1 P1 + 2 P2 (PLATFORM_ADMIN bloqueado). Verificado em runtime.
> - **Fix #3 — notificação `AFTER_COMMIT`** (PR #7): 3 P2.
> - **Fix #4 — `@Version` + numeração atômica** (PRs #10/#11): 4 P2 (lost-update + race de contract/claim number).
> - **Fix #5 — `GlobalExceptionHandler` completo** (PR #9): 1 P1 + 3 P2.
> - **Fix #6 — não confiar em dado do cliente / segredos** (✅ completo): PII não-destrutiva (PR #5, 1 P0), pricing server-side (PR #6, 1 P1), credenciais Meta cifradas em repouso (PR #16, 1 P2), conclusão de Flow idempotente/validada server-side (PR #18, 1 P1).
> - **P0 do WhatsApp Flows** (PR #15): 2 P0 (LazyInit no webhook + NPE `completeSession`).
> - **Lote mecânico** (PR #13): 6 P2 (slug vazio, filtro customerId, paginação, authz CEP, `@Size`, validação de pricing).
> - **Follow-ups de concorrência** (PR #14): 1 P1 + 1 P2 (rotação atômica de refresh token, round-robin get-or-create).
> - **Lote 1 — código morto / no-op** (PR #34): 6 P2 (finders paginados mortos em contract/sinistro, `listSellersByUnit` sem call site, enum `NotificationChannel`, `@Modifying` em service, DI de `assignNextSeller`).
> - **Lote 2A — dashboard/perf** (PR #35): 3 P2 (janela do período meio-aberta no fuso de negócio, agregações `GROUP BY` + `JOIN FETCH` matando o N+1, vendedores escopados por unidade).
> - **Lote 2B — N+1 de listagem** (PR #36): 2 P2 (`@EntityGraph` do contract no financial; documentos em lote + `@EntityGraph` das associações no sinistro).
> - **Lote 3 — RBAC / escopo** (PR #38): 3 P2 (admin busca/desativa tenant inativo; listagem de unidades escopada por `unit_ids` p/ MANAGER/SELLER; SELLER removido da edição de cliente — base compartilhada por unidade).
> - **Lote 4 — auth hardening** (PR #39): 4 P2 (login sem enumeração de contas; logout escopado por tenant; job `@Scheduled` de limpeza de `refresh_tokens` + `@EnableScheduling` + V42 dropa índice duplicado; JWT parseado 1× no filtro).
> - **Lote 5 — round-robin / seller** (PR #40): 4 P2 (auto-atribuição valida ACTIVE+vínculo; `changeStatus` com `validateStatusTransition`+`SellerStatusChangedEvent`; reordenação com posição autoritativa+rotação posicional+validação; V43 remove config morta `method`/`notifyWhenAllOverloaded`).
> - **Lote 6 — notification** (PR #41): 2 P2 (isolamento de canais — falha de e-mail não suprime WhatsApp; remetente white-label por tenant no e-mail com fallback global).
> - **Lote 7 — robustez / public** (PR #42): 4 P2 (funil público só em unidade ativa + `PublicQuotationService` extraído; guardas de NPE no webhook/exchange do WhatsApp; falha de envio do Flow limpa a sessão PENDING + V44 índice único parcial anti-corrida).
> - **Lote 8 — segurança avulsa** (PR #43): 6 P2 (register-flow → 400; `user_id` de auditoria nullable p/ ações de sistema + V45; DELETE de `/files/*` fora do permitAll; handlers 401/403 via `ErrorResponse`; token WDAPI fora da mensagem de erro; +credenciais Meta cifradas já resolvidas no #16).
> - **Lote 9A — avulsos** (PR #44): 5 P2 (blacklist blank→null + paginação/exists; financial VENCIDO→CANCELADO + guarda de dueDate; placa do veículo na auditoria de cotação; `VehicleService.create` com record `CreateVehicleData`).
> - **Lote 9B — refactors** (PR #45): 2 P2 (criação de contrato movida para `ContractCreationListener` — desacopla quotation→contract; download de sinistro unificado num método que devolve record, sem entidade JPA na API).
>
> 🎉 **AUDITORIA 100% REMEDIADA: 113/113 achados resolvidos** (11 P0 + 28 P1 + 74 P2), em 12 lotes / PRs #1–#45. Cada achado traz nota `✅ Resolvido` inline. Follow-ups menores (não-achados) registrados: lock de concorrência do `assignNextSeller`; mover chamadas HTTP (Flow/register-flow) para fora da transação.

Versão navegável (filtros por severidade/módulo/categoria): https://claude.ai/code/artifact/9dacb178-0159-4395-8fc8-956af6a0b922

---

## Tema sistêmico — raiz de 9 dos 11 P0

Os handlers chamam `tenantAccessValidator.validateAccess(tenantId)`, que só confere o **tenant** do path contra o JWT. **Ninguém valida que a `unitId` do path pertence àquele tenant**, e as queries filtram apenas por `unit_id`. Um ADMIN do tenant A passa sua própria `tenantId` + a `unitId` de outra operadora e lê/escreve dados alheios (IDOR cross-tenant). O claim `unit_ids` já viaja no JWT — mas nunca é consumido. Aparece idêntico em: `blacklist`, `contract`, `customer`, `dashboard`, `pricing`, `quotation`, `sinistro`, `vehicle` (e `financial`/`seller` como P1).

## Correções de causa-raiz (transversais)

1. **✅ `validateUnitAccess(tenantId, unitId)` obrigatório** — _resolveu: 8 P0 + 2 P1._ **Feito em `ce6650a`.** Criado no `TenantAccessValidator` (confere `Unit.tenant.id == tenantId` via `existsByIdAndTenantId` e, p/ MANAGER/SELLER, `unitId ∈ unit_ids` do JWT) e chamado em todo handler namespaced por unidade. Tornar a skill `star-multitenant-review` gate de PR.
2. **✅ Bean `RoleHierarchy`** — _resolveu: 403 indevidos (PLATFORM_ADMIN) — 1 P1 + 2 P2._ **Feito em `cb5fa95` (PR #3).** `PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER` publicado no `SecurityConfig` — no Spring Security 7.0.3 basta o bean (method security auto-detecta), fazendo o bypass já existente no validator funcionar em todo `@PreAuthorize`. Verificado em runtime (audit-logs → 200).
3. **✅ Efeitos de status via `@TransactionalEventListener(AFTER_COMMIT)`** — _resolveu: notificação fantasma — 3 P2._ **Feito no PR #7.** Contract/Sinistro notification listeners → `@TransactionalEventListener(AFTER_COMMIT)` + `@Async`; auditoria síncrona permanece; `notificationExecutor` com rejection handler + shutdown gracioso.
4. **✅ `@Version` no `BaseEntity` + numeração atômica** — _resolveu: lost updates + races de numeração — 4 P2._ **Feito nos PRs #10 (Parte A) e #11 (Parte B).** `@Version` (V38, 21 tabelas) → optimistic locking nas transições de status (2ª escrita concorrente → 409); `MAX+1` de contract/claim number trocado por contador atômico `number_sequence` + upsert `ON CONFLICT ... RETURNING` (V39, com seed do MAX atual). **Follow-ups próprios (fora do #4):** rotação de refresh token (UPDATE atômico) e round-robin GET-cria-no-read — o `@Version` mitiga mas não é o fix limpo.
5. **✅ Completar o `GlobalExceptionHandler`** — _resolveu: 500 falsos no Sentry — 1 P1 + 3 P2._ **Feito no PR #9.** Handlers p/ `HttpMessageNotReadable`/type mismatch/`ConstraintViolation`/`DateTimeException`→400, `IllegalStateException`→409, e `ErrorResponseException` preservando 4xx do framework. `ExternalApiException` movida p/ `shared/exception`.
6. **🟡 Não confiar em dado do cliente** — _fluxo público ✅ (PRs #5/#6); WhatsApp/credenciais pendente._ **Feito:** upsert por e-mail/CPF não-destrutivo (P0) + pricing recomputado server-side (P1) no fluxo público. **Pendente:** sessão do WhatsApp Flow server-side; cifrar credenciais Meta em repouso.

---

## ▶ Fix #1 — ✅ CONCLUÍDO: `validateUnitAccess` (matou os IDOR de unitId)

Achados endereçados diretamente por este fix (validar `unitId → tenant` + consumir `unit_ids` do JWT). Os P0 são o IDOR de escopo por unidade; os P1 `financial`/`seller` são a mesma classe de falha de autorização por unidade. **Todos os 10 resolvidos em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08).

| Status | Sev | Módulo | Arquivo:linha | Achado |
|--------|-----|--------|---------------|--------|
| ✅ | P0 | `blacklist` | `blacklist/api/BlacklistController.java:35` | list e delete confiam no unitId do path sem validar que a unit pertence ao tenant (IDOR cross-tenant de leitura e escrita) |
| ✅ | P0 | `contract` | `contract/api/ContractController.java:43` | unitId do path nunca validado contra o tenant — IDOR cross-tenant em list/getById/updateStatus |
| ✅ | P0 | `customer` | `customer/application/service/CustomerService.java:184` | IDOR cross-tenant: unitId do path nunca é validado contra o tenant nos fluxos de leitura/escrita |
| ✅ | P0 | `dashboard` | `dashboard/application/service/DashboardService.java:61` | IDOR cross-tenant: unitId do query param nunca é validado contra o tenant |
| ✅ | P0 | `pricing` | `pricing/application/service/PricingRuleService.java:32` | IDOR cross-tenant: listActive/update/delete confiam no unitId do path sem validar que a Unit pertence ao tenant |
| ✅ | P0 | `quotation` | `quotation/application/service/QuotationService.java:138` | IDOR cross-tenant via unitId em list/getById/updateStatus — unit do path nunca é validada contra o tenant |
| ✅ | P0 | `sinistro` | `sinistro/application/service/SinistroService.java:70` | unitId do path nunca é validado contra o tenant — IDOR cross-tenant de leitura e escrita em todo o módulo |
| ✅ | P0 | `vehicle` | `vehicle/api/VehicleLookupController.java:34` | unitId do path nunca validado contra o tenant no lookup — leitura cross-tenant de pricing rules e blacklist |
| ✅ | P1 | `financial` | `financial/application/service/FinancialEntryService.java:112` | unitId do path não é validado contra o tenant em list/getById/updateStatus — IDOR entre unidades e entre tenants |
| ✅ | P1 | `seller` | `account/api/UnitController.java:108` | GET /units/{unitId}/sellers sem @PreAuthorize expõe e-mails e telefones de vendedores a qualquer role, inclusive SELLER |

> Padrão de referência no próprio código (o que **já** faz certo): `BlacklistService.create` usa `unitRepository.findByIdAndTenantId(unitId, tenantId)`; idem `SellerService`, `VehicleService`, `UnitService`. O fix propaga esse padrão (ou um `validateUnitAccess` central) para os fluxos de list/get/update/delete. `seller` (P1) é a variante de `@PreAuthorize` ausente no endpoint de listagem de vendedores por unidade.

---

## Todos os achados

Agrupados por severidade e módulo. Cada achado traz o problema, o cenário de falha concreto e a correção sugerida.

## 🔴 P0 — Crítico  (11)

### `blacklist`

#### ✅ RESOLVIDO · P0 · list e delete confiam no unitId do path sem validar que a unit pertence ao tenant (IDOR cross-tenant de leitura e escrita)

`blacklist/api/BlacklistController.java:35` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — `list`/`create`/`delete` agora chamam `tenantAccessValidator.validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** tenantAccessValidator.validateAccess(tenantId) só compara o tenantId do path com o JWT. Em seguida, GET (linha 35) chama blacklistService.listActive(unitId) e DELETE (linha 58) chama blacklistService.delete(unitId, entryId), e nenhum dos dois métodos do service (BlacklistService.java:28 e :55) verifica que a unit pertence ao tenant validado — as queries findAllByUnitIdAndActiveTrue e findByIdAndUnitId filtram apenas por unit_id. O método create (BlacklistService.java:39) faz a checagem correta via unitRepository.findByIdAndTenantId(unitId, tenantId), padrão seguido por todos os outros módulos (SellerService:55, VehicleService:33, UnitService:53...), confirmando que a omissão em list/delete é um desvio do invariante 'nunca confie em tenantId/unitId do path sem validar'.
- **Cenário de falha:** ADMIN do tenant A chama GET /api/v1/tenants/{tenantA}/units/{unitDoTenantB}/blacklist — validateAccess(tenantA) passa (tenant do próprio JWT) e a resposta lista todas as entradas de blacklist da unit do tenant B, incluindo seus UUIDs. Com um id vazado, DELETE /api/v1/tenants/{tenantA}/units/{unitDoTenantB}/blacklist/{entryId} seta active=false na entrada do tenant B: veículos que a operadora B bloqueou passam a ser cotados normalmente (VehicleLookupService:87 deixa de barrar), corrompendo a regra de negócio de outro tenant sem nenhum rastro de autorização.
- **Correção:** Passar tenantId a listActive e delete e resolver a unit com unitRepository.findByIdAndTenantId(unitId, tenantId) (como já faz o create), ou trocar os finders por variantes que também filtram tenant (findAllByUnitIdAndUnitTenantIdAndActiveTrue / findByIdAndUnitIdAndTenantId). Alternativa alinhada ao padrão do projeto: tornar o repositório JpaSpecificationExecutor e compor DataScopeSpecs.inUnit(unitId) com um spec de tenant.

### `contract`

#### ✅ RESOLVIDO · P0 · unitId do path nunca validado contra o tenant — IDOR cross-tenant em list/getById/updateStatus

`contract/api/ContractController.java:43` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — todos os handlers (`list`/`getById`/`updateStatus`) migrados para `tenantAccessValidator.validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** Todos os handlers chamam apenas tenantAccessValidator.validateAccess(tenantId), que compara o tenantId do path com o do JWT — mas o unitId do path nunca é validado. No service, o escopo é feito exclusivamente por unidade: list/getById usam DataScopeSpecs.inUnit(unitId) (ContractService.java:60,77) e updateStatus usa contractRepository.findByIdAndUnitId(contractId, unitId) (ContractService.java:164), sem nenhuma cláusula tenant_id e sem conferir o unitId contra Unit.tenant ou contra a claim unit_ids do JWT (CustomUserDetails.unitIds existe mas não é usada em lugar nenhum fora do auth). Como não há filtro global de tenant no Hibernate, a query retorna contratos de qualquer unidade do banco.
- **Cenário de falha:** Usuário MANAGER autenticado no tenant A chama GET /api/v1/tenants/{tenantA}/units/{unitId-do-tenant-B}/contracts — validateAccess(tenantA) passa (tenant do path bate com o JWT) e inUnit(unitB) lista todos os contratos do tenant B (nome, e-mail, telefone e CPF dos associados via CustomerSummary). Pior: PUT .../contracts/{id}/status com o mesmo truque permite suspender/cancelar contrato de outro tenant (findByIdAndUnitId acha o contrato pela unidade alheia). unitIds de tenants são UUIDs enumeráveis por vazamento em outros endpoints/logs.
- **Correção:** Validar o vínculo unidade→tenant antes da lógica: criar tenantAccessValidator.validateUnitAccess(tenantId, unitId) (conferindo Unit.tenant.id == tenantId e, para roles não-admin, unitId ∈ userDetails.getUnitIds()) e chamar em todos os handlers; ou, no mínimo, adicionar cláusula tenant_id (do TenantContextHolder) em DataScopeSpecs/finders. Aplicar o mesmo fix nos demais módulos que seguem esse padrão (quotation, sinistro, etc.).

### `customer`

#### ✅ RESOLVIDO · P0 · IDOR cross-tenant: unitId do path nunca é validado contra o tenant nos fluxos de leitura/escrita

`customer/application/service/CustomerService.java:184` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — todos os handlers do `CustomerController` e do `CustomerInteractionController` (incl. sub-recurso de endereços) migrados para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** Apenas create() valida que a Unit pertence ao Tenant (findUnitOrThrow, linha 179-182). Todos os demais métodos — getById, list, update, delete, addAddress, listAddresses, updateAddress, deleteAddress — recebem só o unitId e consultam findByIdAndUnitId/findAllByUnitId sem nenhum vínculo com o tenantId validado. O controller (CustomerController.java:50, 61, 73, 84, 100, 111, 124, 136) chama tenantAccessValidator.validateAccess(tenantId) mas depois passa somente unitId ao service. O TenantAccessValidator só compara o tenantId do path com o do JWT; o claim unit_ids do JWT é parseado no JwtAuthenticationFilter mas nunca consumido (grep de getUnitIds não encontra uso). O mesmo buraco existe em CustomerInteractionService (linhas 28, 46, 51-54): create grava interação com tenantId derivado do customer da OUTRA operadora e authorId do atacante. Módulos vizinhos fazem certo (SellerService.java:55 e QuotationService.java:241 usam unitRepository.findByIdAndTenantId), confirmando que é desvio do padrão.
- **Cenário de falha:** Usuário autenticado do tenant A (qualquer role, até SELLER) chama GET /api/v1/tenants/{tenantA}/units/{unitDoTenantB}/customers — validateAccess(tenantA) passa (bate com o JWT) e findAllByUnitId(unitDoTenantB) devolve todos os associados (nome, e-mail, telefone, CPF, endereço) de outra operadora. PUT/DELETE nos mesmos paths alteram/soft-deletam dados do tenant B; POST .../interactions grava interações no tenant B.
- **Correção:** Em todos os métodos do CustomerService e CustomerInteractionService, receber tenantId e resolver a unidade via unitRepository.findByIdAndTenantId(unitId, tenantId) (ou trocar os finders para findByIdAndUnitIdAndTenantId / adicionar cláusula c.unit.tenant.id = :tenantId). Idealmente, também validar unitId contra CustomUserDetails.getUnitIds() para roles não-admin.

### `dashboard`

#### ✅ RESOLVIDO · P0 · IDOR cross-tenant: unitId do query param nunca é validado contra o tenant

`dashboard/application/service/DashboardService.java:61` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — `DashboardController.getDashboard` agora chama `validateUnitAccess(tenantId, unitId)` quando `unitId != null` (e `validateAccess(tenantId)` no ramo tenant-wide), amarrando o `unitId` do query param ao tenant e ao claim `unit_ids`. **Observação:** o achado irmão P1 "SELLER vê métricas do tenant inteiro" (escopo `ownedBySeller` no service quando `unitId` é nulo) **continua aberto** — não faz parte deste fix.

- **Problema:** O `unitId` chega como `@RequestParam` opcional no DashboardController (linha 32) e é repassado direto ao service. `tenantAccessValidator.validateAccess(tenantId)` valida apenas o tenant do path. Quando `unitId != null`, TODAS as queries do ramo de unidade filtram somente por `unit_id`, sem tenant: `contractRepository.countByUnitIdAndStatus(unitId, ...)` (L62), `quotationRepository.countByUnitIdAndStatus(...)` (L63), `sinistroRepository.countByUnitIdAndStatus(...)` (L64/82-83/115), `customerRepository.countByUnitId(unitId)` (L65) e `countByUnitIdAndStatusAndCreatedAtBetween` (L93). São derived queries confirmadas nos repositórios (ex.: ContractRepository.java:29, CustomerRepository.java:35) — nenhuma tem cláusula de tenant. Em nenhum ponto se verifica que a Unit pertence ao tenant do JWT, nem que está nos `unit_ids` do usuário (CustomUserDetails.getUnitIds existe mas não é consultado).
- **Cenário de falha:** Usuário autenticado do tenant A (qualquer role, até SELLER) chama GET /api/v1/tenants/{tenantA}/dashboard?unitId=<UUID de uma unit do tenant B>. validateAccess(tenantA) passa (bate com o JWT) e a resposta retorna contratos ativos, cotações por status, sinistros por status e total de associados da unidade do tenant B — vazamento de métricas de negócio entre operadoras concorrentes. UUIDs de unit vazam em URLs, logs e integrações (ex.: phone_number_id→Unit no WhatsApp).
- **Correção:** Antes de usar o unitId, carregar a Unit e validar `unit.getTenant().getId().equals(tenantId)` (404/403 caso contrário), ou trocar as derived queries por variantes `countByUnitIdAndUnitTenantIdAnd...`/Specifications combinando `inUnit(unitId)` com filtro de tenant. Adicionalmente, para roles não-OWNER/ADMIN, checar `userDetails.getUnitIds().contains(unitId)`.

### `pricing`

#### ✅ RESOLVIDO · P0 · IDOR cross-tenant: listActive/update/delete confiam no unitId do path sem validar que a Unit pertence ao tenant

`pricing/application/service/PricingRuleService.java:32` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — `list`/`create`/`update`/`delete` do `PricingRuleController` migrados para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** O controller chama tenantAccessValidator.validateAccess(tenantId) (que só compara o tenant do path com o do JWT) e então delega passando apenas unitId: listActive(unitId) usa findAllByUnitIdAndActiveTrue(unitId) (linha 33), e update/delete usam findByIdAndUnitId(ruleId, unitId) (linhas 66 e 85) — nenhum deles verifica que a Unit pertence ao tenantId validado. O padrão correto existe no próprio create (linha 43: unitRepository.findByIdAndTenantId(unitId, tenantId)) e é o padrão do resto do codebase (SellerService, VehicleService, BlacklistService, UnitService etc.), mas foi omitido nos outros três métodos. Viola o invariante 'NUNCA confiar em tenantId/unitId do path sem validar'.
- **Cenário de falha:** ADMIN do tenant A (JWT tenant_id=A) chama GET/PUT/DELETE /api/v1/tenants/A/units/{unitId-do-tenant-B}/pricing-rules[/{ruleId}]. validateAccess(A) passa porque o tenant do path bate com o JWT; o service então lista todas as regras de preço da unidade do tenant B, ou altera/desativa (delete = soft-delete) uma regra de precificação do concorrente, corrompendo os preços gerados nas cotações dele.
- **Correção:** Passar tenantId do controller para listActive/update/delete e validar a Unit com unitRepository.findByIdAndTenantId(unitId, tenantId) (como no create), ou trocar os finders por variantes escopadas por tenant (findByIdAndUnitIdAndTenantId / findAllByUnitIdAndUnit_Tenant_Id...).

### `quotation`

#### ✅ RESOLVIDO · P0 · IDOR cross-tenant via unitId em list/getById/updateStatus — unit do path nunca é validada contra o tenant

`quotation/application/service/QuotationService.java:138` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — todos os handlers do `QuotationController` (`create`/`list`/`getById`/`updateStatus`) migrados para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** Em `list` (linha 138), `getById` (linha 156) e `updateStatus` (linha 170 via `findByIdAndUnitId`), o `unitId` vindo do path é usado diretamente em `DataScopeSpecs.inUnit(unitId)` / `findByIdAndUnitId(id, unitId)` sem nunca verificar que a unidade pertence ao `tenantId` validado. `TenantAccessValidator.validateAccess` (chamado no controller) só compara o `tenantId` do path com o do JWT — o `unitId` é confiado cegamente. `DataScopeSpecs.inUnit` filtra apenas `unit.id = :unitId`, sem cláusula de tenant. Apenas `create` faz o certo (`findUnitOrThrow(unitId, tenantId)`, linha 68). Nada mais no pipeline (JwtAuthenticationFilter, interceptor) valida unit — o claim `unit_ids` do JWT existe mas não é usado em lugar nenhum das rotas de quotation.
- **Cenário de falha:** Usuário autenticado do tenant A (qualquer role, até SELLER — que resolve o próprio sellerId mas o filtro de unit continua cruzado) chama `GET /api/v1/tenants/{tenantA}/units/{unitDoTenantB}/quotations`: `validateAccess(tenantA)` passa (bate com o JWT) e a query retorna todas as cotações do tenant B naquela unit — nomes, e-mails, telefones, CPD/placa de associados de outra operadora. Pior: com os IDs obtidos, `PUT .../quotations/{id}/status` opera sobre a cotação do tenant B (aprovar/rejeitar/converter, inclusive gerando contrato no tenant da vítima).
- **Correção:** Em todo método do service que recebe `unitId`, resolver a unit com `unitRepository.findByIdAndTenantId(unitId, tenantId)` (como `create` já faz) — o controller passa `tenantId` ao service — ou adicionar o filtro de tenant na Specification (`cb.equal(root.get("tenant").get("id"), tenantId)`). Idealmente também validar `unitId` contra o claim `unit_ids` do JWT para roles não-admin. O mesmo padrão furado se repete em ContractService/SinistroService — vale auditoria transversal.

### `shared`

#### ✅ RESOLVIDO · P0 · Endpoint público de cotação permite sobrescrever PII de qualquer Customer existente (upsert por e-mail sem autenticação)

`shared/api/PublicController.java:74` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `26efe9e`** (PR #5, `fix/public-quotation-pii`, 2026-07-09) — `CustomerService.findOrCreateByEmail` virou find-or-create **não-destrutivo**: não delega mais ao `create` (upsert); se já existe Customer na unidade (por e-mail ou CPF), retorna-o **sem alterar nenhum campo**. Helper `insertNewCustomer` extraído; `CustomerService.create` (CRUD autenticado) intocado. Teste `CustomerServiceFindOrCreateTest`.

- **Problema:** createQuotation (POST /api/v1/public/units/{unitId}/quotations, permitAll) monta um CreateQuotationRequest e chama quotationService.create, que delega a CustomerService.findOrCreateByEmail → create. O create faz UPSERT: se já existe customer com aquele e-mail na unidade (customerRepository.findByEmailAndUnitId), ele executa setName/setPhone/setCpf com os dados vindos do request público e salva. Ou seja, um request anônimo com o e-mail de um associado existente reescreve nome, telefone e CPF desse associado no banco do tenant. O unitId necessário é público (exposto por GET /api/v1/public/units/slug/{slug}).
- **Cenário de falha:** Atacante obtém unitId via /api/v1/public/units/slug/{slug} e faz POST /api/v1/public/units/{unitId}/quotations com customerEmail="associado@real.com", customerName="Hacked", customerPhone="000". O Customer existente com esse e-mail tem name/phone/cpf sobrescritos — corrupção de dados de PII sem autenticação; notificações futuras (e-mail/WhatsApp) do associado passam a ir para o telefone do atacante.
- **Correção:** No fluxo público, nunca fazer upsert destrutivo: criar sempre um lead novo (ou só associar ao customer existente SEM atualizar seus campos). Alternativamente, exigir verificação (OTP/WhatsApp) antes de mesclar com um customer existente.

### `sinistro`

#### ✅ RESOLVIDO · P0 · unitId do path nunca é validado contra o tenant — IDOR cross-tenant de leitura e escrita em todo o módulo

`sinistro/application/service/SinistroService.java:70` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — todos os 7 handlers do `SinistroController` (incl. upload/download/delete de documentos) migrados para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** O controller só chama tenantAccessValidator.validateAccess(tenantId), que valida apenas o tenantId do path contra o JWT (TenantAccessValidator.java:12-24). O unitId do path nunca é verificado — nem que pertence ao tenant, nem contra o claim unit_ids do JWT. Todas as operações do service escopam SOMENTE por unitId: create usa contractRepository.findByIdAndUnitId (linha 70, sem filtro de tenant), list usa DataScopeSpecs.inUnit(unitId) (linha 100, que filtra só unit.id — DataScopeSpecs.java:11-13), getById/updateStatus/addDocument/downloadDocument/deleteDocument usam findByIdAndUnitId via findSinistroOrThrow (linha 272-275). Os demais módulos do sistema resolvem isso com unitRepository.findByIdAndTenantId(unitId, tenantId) (ex.: VehicleService.java:33, BlacklistService.java:39, QuotationService.java:241, FinancialEntryService.java:181) — o módulo sinistro é o desvio. Efeito colateral adicional no create: generateClaimNumber(tenantId) usa o tenant do path, mas o sinistro é salvo com tenant = contract.getTenant() (linha 80), então num ataque a sequência é calculada contra o tenant errado, podendo colidir com uq_claim_number_tenant.
- **Cenário de falha:** Usuário OWNER/ADMIN/MANAGER autenticado no tenant A descobre/enumera um unitId do tenant B e chama GET /api/v1/tenants/{A}/units/{unitB}/sinistros — validateAccess(A) passa (é o próprio tenant do JWT), inUnit(unitB) retorna a página inteira de sinistros do tenant B com nome, CPF do associado e placa do veículo. O mesmo vale para PUT /{sinistroId}/status (altera status de sinistro de outro tenant, aprova/nega/paga), POST com contractId do tenant B (cria sinistro em contrato alheio e recebe CPF/placa na resposta), e download de documentos (laudos, BOs) de outro tenant.
- **Correção:** No início de cada método do service (ou num helper), resolver a unidade com unitRepository.findByIdAndTenantId(unitId, tenantId) e lançar EntityNotFoundException se ausente, como fazem VehicleService/BlacklistService/QuotationService — passando o tenantId do path (já validado contra o JWT) para todos os métodos do service. Opcionalmente também checar userDetails.getUnitIds() para roles não-admin.

### `vehicle`

#### ✅ RESOLVIDO · P0 · unitId do path nunca validado contra o tenant no lookup — leitura cross-tenant de pricing rules e blacklist

`vehicle/api/VehicleLookupController.java:34` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — `VehicleLookupController.lookup` migrado para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids` antes de consultar blacklist/pricing.

- **Problema:** O handler `lookup` chama `tenantAccessValidator.validateAccess(tenantId)` (que valida apenas o tenant do JWT), mas repassa o `unitId` do path direto ao service sem verificar que a Unit pertence ao tenant. `VehicleLookupService.lookup` usa esse unitId em `blacklistService.isBlacklisted(unitId, ...)` (linha 87) e `pricingRuleService.findMatchingRule(unitId, ...)` (linha 108), e ambos os repositórios filtram SOMENTE por unit_id — sem join com tenant. Compare com `VehicleService.create` e `BlacklistService.create`, que corretamente fazem `unitRepository.findByIdAndTenantId(unitId, tenantId)`. Além do vazamento cross-tenant, um SELLER também consegue consultar pricing de units do próprio tenant às quais não está associado (o `unit_ids` do JWT em CustomUserDetails nunca é checado aqui). Viola o invariante 'NUNCA confiar em tenantId/unitId do path sem validar'.
- **Cenário de falha:** Usuário autenticado do tenant A (qualquer role, inclusive SELLER) faz POST /api/v1/tenants/{tenantA}/units/{unitDoTenantB}/vehicles/lookup com uma placa válida. validateAccess passa (tenantA bate com o JWT), e a resposta retorna a regra de preço da unit do tenant B aplicada ao veículo (mensalidade, taxa de adesão, faixas FIPE — dado comercial sensível do concorrente), além de permitir sondar a blacklist daquela unit.
- **Correção:** No início do fluxo (controller ou service), resolver a unit com `unitRepository.findByIdAndTenantId(unitId, tenantId).orElseThrow(EntityNotFoundException::new)`, e adicionalmente validar `unitId` contra os `unit_ids` do JWT para roles não-admin, seguindo o padrão dos demais services do módulo.

### `whatsapp`

#### ✅ RESOLVIDO · P0 · LazyInitializationException ao acessar Tenant fora de transação quebra todo o processamento de webhook

`whatsapp/application/service/WhatsAppWebhookService.java:59` · _Bug/Correção_

> ✅ **Resolvido em `fix/whatsapp-flows-p0`** (PR #15, 2026-07-09) — finder `findByWhatsappPhoneNumberIdWithTenant` com `JOIN FETCH u.tenant` (tenant eager, sem LazyInit) + `try/catch` no controller (webhook sempre responde 200 à Meta). Teste `WhatsAppFlowFixesTest`.

- **Problema:** processRawEvent não é @Transactional e open-in-view=false (application-dev/prod.properties linha 8). Unit.tenant é FetchType.LAZY (Unit.java:15-17). A Unit é carregada por unitRepository.findByWhatsappPhoneNumberIdAndWhatsappEnabledTrue (transação read-only do próprio repositório, que fecha ao retornar), então unit.getTenant() devolve um proxy detached e tenant.getWhatsappAppSecret() na linha 59 lança LazyInitializationException. O mesmo vale para tenant.getWhatsappFlowId() (linha 93) e tenant.getWhatsappAccessToken() nos envios. Como o controller (WhatsAppWebhookController.receive:62) não captura exceções — apesar do comentário 'Meta exige 200 OK imediato' — o webhook responde 500 e a Meta entra em ciclo de reentrega, podendo desabilitar o webhook.
- **Cenário de falha:** Qualquer mensagem de WhatsApp recebida em produção (profile prod, open-in-view=false): webhook POST → findUnit carrega Unit → transação do repositório fecha → tenant.getWhatsappAppSecret() → LazyInitializationException 'could not initialize proxy - no Session' → 500 para a Meta → reentregas repetidas; nenhuma cotação via Flow jamais é criada.
- **Correção:** Anotar processRawEvent com @Transactional(readOnly=false) ou criar um finder com JOIN FETCH (ex: @Query("SELECT u FROM Unit u JOIN FETCH u.tenant WHERE u.whatsappPhoneNumberId = :id AND u.whatsappEnabled = true")). Adicionalmente, envolver webhookService.processRawEvent em try/catch no controller para honrar o contrato de 200 imediato da Meta.

#### ✅ RESOLVIDO · P0 · NPE garantido em completeSession(flowToken, null) — cotação criada é revertida e webhook responde 500

`whatsapp/application/service/WhatsAppFlowSessionService.java:94` · _Bug/Correção_

> ✅ **Resolvido em `fix/whatsapp-flows-p0`** (PR #15, 2026-07-09) — assinatura `completeSession(String flowToken, UUID quotationId)`, vínculo via `getReferenceById` (persiste o `quotation_id` da V36 que nunca era gravado), log null-safe; caller passa `quotation.id()`. Sem NPE → a cotação não é mais revertida.

- **Problema:** O único caller, WhatsAppFlowCompletionService.process (linha 87), chama sessionService.completeSession(data.flowToken(), null) — passa null porque só tem o DTO QuotationResponse, não a entidade. Dentro de completeSession, a linha 94 faz log.info("Sessão {} concluída, cotação={}", flowToken, quotation.getId()) → NullPointerException. Como process é @Transactional e a NPE ocorre fora do try/catch que envolve apenas quotationService.create (linhas 76-84), a transação inteira é revertida — a Quotation recém-criada é desfeita, a sessão nunca vira COMPLETED, a mensagem de confirmação nunca é enviada e o webhook devolve 500 (reentrega da Meta repete o ciclo). Efeito colateral adicional: o vínculo session.quotation (coluna quotation_id da V36) nunca é persistido em nenhum caminho do código.
- **Cenário de falha:** Usuário conclui o Flow → nfm_reply chega → cotação criada com sucesso → completeSession(token, null) → NPE em quotation.getId() → rollback da cotação → 500 → Meta reenvia o webhook → novo ciclo criar-e-reverter (com FIPE/customer side effects repetidos).
- **Correção:** Mudar a assinatura para completeSession(String flowToken, UUID quotationId), setar a referência via JPA getReferenceById (ou aceitar null com log null-safe), e logar quotation != null ? quotation.getId() : "n/a". No caller, passar quotation.id() do QuotationResponse.

## 🟠 P1 — Alto  (28)

### `account`

#### ✅ RESOLVIDO · P1 · Update de usuário por um tenant altera campos globais do User e pode desativar o login em todos os tenants

`account/application/service/UserService.java:99` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/auth-account-security`** (PR #31, 2026-07-10) — `update` passou a escopar o flag `active` à **membership** (`UserTenantRole.setActive`) deste tenant, nunca ao `User` global — desativar um usuário no tenant A não bloqueia mais o login dele no tenant B. `toResponse` reflete `membership.isActive()`. Teste `UserServiceTest`. (Resíduo menor: `fullName`/`phone` seguem globais; restringi-los a self/PLATFORM_ADMIN é enhancement — o finding trata a desativação cross-tenant como o núcleo P1.)

- **Problema:** User é entidade global compartilhada entre tenants (UserService.create anexa um usuário existente por e-mail a outro tenant). Porém UserService.update(tenantId, userId, ...) aplica fullName/phone/active direto na entidade User global (linhas 97-99), não na membership (UserTenantRole). AuthService.login (linha 48) rejeita login quando user.isActive()==false — ou seja, um ADMIN de um tenant consegue bloquear/alterar o usuário em TODOS os tenants. Compare com remove(), que corretamente desativa só a membership.
- **Cenário de falha:** Usuário maria@x.com é membro dos tenants A e B. ADMIN do tenant A chama PUT /api/v1/tenants/{A}/users/{maria}/ com {"active": false} → user.active=false global → Maria não consegue mais logar nem no tenant B (AuthService lança 'Conta de usuário desativada'). O mesmo endpoint permite ao tenant A renomear/alterar telefone que o tenant B enxerga.
- **Correção:** Fazer update escopado: active deve setar membership.setActive(...) (como remove faz); fullName/phone globais só deveriam ser editáveis pelo próprio usuário ou por PLATFORM_ADMIN. No mínimo, remover 'active' do UpdateUserRequest e usar remove()/reativação de membership.

#### ✅ RESOLVIDO · P1 · remove() soft-deleta a membership mas nenhuma query filtra active — usuário removido continua listado/editável e nunca pode ser re-adicionado

`account/application/service/UserService.java:106` · _Bug/Correção_

> ✅ **Resolvido em `fix/auth-account-security`** (PR #31, 2026-07-10) — `listByTenant` usa `findAllByTenantIdAndActiveTrue`; `getById`/`update`/`changeRole`/`remove` usam `findByUserIdAndTenantIdAndActiveTrue` (helper `findActiveMembershipOrThrow`) → usuário removido some da listagem e deixa de ser operável. `create` com o mesmo e-mail **reativa** a membership inativa (`setActive(true)` + role) em vez de barrar com "já é membro" — fim do beco-sem-saída. Teste `UserServiceTest`.

- **Problema:** UserService.remove seta membership.active=false, mas: (a) listByTenant usa findAllByTenantId sem filtro de active → usuário 'removido' segue aparecendo na listagem; (b) getById/update/changeRole usam findByUserIdAndTenantId sem filtro → seguem funcionando sobre a membership inativa; (c) create() para e-mail existente usa existsByUserIdAndTenantId (linha 44), que retorna true para membership inativa e lança 'Usuário já é membro deste tenant'. Resultado: não existe caminho de reativação — remover um usuário o torna permanentemente irrecuperável naquele tenant, embora continue visível na UI.
- **Cenário de falha:** ADMIN faz DELETE /tenants/{T}/users/{U} (204). GET /tenants/{T}/users ainda lista U como membro. Depois tenta POST /tenants/{T}/users com o mesmo e-mail para re-adicionar → 400 'Usuário já é membro deste tenant'. U não consegue logar (membership.active=false em AuthService linha 85) e ninguém consegue reativá-lo.
- **Correção:** Filtrar active=true em findAllByTenantId/findByUserIdAndTenantId (ou variantes dedicadas) e, no create(), reativar a membership inativa existente (setActive(true) + role) em vez de lançar erro.

#### ✅ RESOLVIDO · P1 · Endpoints públicos /tenants/slug/** e /tenants/domain/** expõem TenantResponse completo (CNPJ, e-mail, telefone, endereço, ownerId, WABA ID) sem autenticação

`account/api/TenantController.java:48` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/public-tenant-response-leak`** (PR #23, 2026-07-10) — novo DTO enxuto `PublicTenantResponse` (id, slug, name, logoUrl, primaryColor, customDomain) devolvido por `getBySlug`/`getByDomain` (via `toPublicResponse`), em vez do `TenantResponse` completo. PII/dados de negócio e config de WhatsApp deixam de sair sem autenticação. Teste `TenantPublicResponseTest` (serializa e prova ausência de cnpj/ownerId/email/phone/address/whatsapp no JSON público). Mesma correção fecha o achado-irmão do módulo `config`.

- **Problema:** GET /api/v1/tenants/slug/{slug} e /domain/{domain} são permitAll no SecurityConfig (linhas 38-39) — existem para branding do frontend (logo/cor). Porém TenantService.getBySlug/getByDomain devolvem o mesmo TenantResponse completo dos endpoints autenticados: cnpj, phone, email, endereço completo, emailFromAddress/Name, ownerId (UUID do usuário dono), whatsappWabaId, whatsappFlowId e flags de credenciais configuradas. Qualquer pessoa não autenticada enumera slugs e coleta PII/dados de negócio de todas as operadoras.
- **Cenário de falha:** curl anônimo GET /api/v1/tenants/slug/associacao-x → 200 com CNPJ, telefone, e-mail, endereço da operadora, UUID do owner (útil para ataques subsequentes) e o WABA ID do WhatsApp Business.
- **Correção:** Criar um TenantPublicResponse enxuto (id, slug, name, logoUrl, primaryColor) para getBySlug/getByDomain e manter o TenantResponse completo apenas nas rotas autenticadas.

#### ✅ RESOLVIDO · P1 · Criar usuário com e-mail já existente anexa usuário de outra plataforma/tenant sem consentimento e devolve seus dados pessoais

`account/application/service/UserService.java:41` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/auth-account-security`** (PR #31, 2026-07-10) — mesmo tratamento do módulo seller (decisão do usuário: rejeitar). `create` só reutiliza um User existente para **reativar** a membership deste tenant; se o User existe mas é de OUTRO tenant (sem membership aqui), lança erro **genérico** sem ecoar `fullName`/`phone` — fim do oráculo de enumeração + vazamento de PII cross-tenant + membership sem opt-in. Teste `UserServiceTest`.

- **Problema:** No branch de e-mail existente (linhas 41-55), UserService.create ignora silenciosamente a senha/nome enviados, vincula o usuário global ao tenant do chamador e retorna o UserResponse com fullName e phone reais do usuário. Um ADMIN de qualquer tenant, conhecendo apenas um e-mail, confirma que ele existe na plataforma e colhe nome completo e telefone de um usuário de outro tenant (enumeração + vazamento de PII cross-tenant). O usuário-alvo passa a ser membro do tenant sem qualquer opt-in.
- **Cenário de falha:** ADMIN do tenant X faz POST /tenants/{X}/users com email de um usuário do tenant concorrente Y e senha qualquer → 201 com fullName e phone reais da pessoa, que agora é membro (SELLER, por ex.) do tenant X sem saber.
- **Correção:** Para e-mail já existente, usar fluxo de convite (aceite pelo usuário) ou pelo menos não retornar dados do usuário existente e responder de forma indistinguível (evitar oráculo de enumeração).

### `auth`

#### ✅ RESOLVIDO · P1 · Refresh não revalida User.active nem Tenant.active — usuário desativado mantém acesso indefinidamente

`auth/application/service/AuthService.java:126` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/auth-account-security`** (PR #31, 2026-07-10) — `refresh` passou a rejeitar `!user.isActive()` (→ 401 `InvalidCredentialsException`), inclusive no caminho PLATFORM_ADMIN; `loginAsTenantUser` (usado por login **e** refresh) valida também `Tenant.isActive()`. Usuário/tenant desativado não renova mais a sessão indefinidamente. Teste `AuthServiceRefreshReuseTest`. (Resíduo menor: o access token já emitido vive até expirar — TTL 15min; revogar tokens na desativação via listener é enhancement opcional.)

- **Problema:** AuthService.refresh() carrega o User (linha 126) e emite novos tokens via loginAsPlatformAdmin/loginAsTenantUser sem checar user.isActive() — a checagem existe só no login() (linha 48). loginAsTenantUser revalida apenas membership.isActive(), e nenhum dos dois caminhos checa Tenant.isActive(). Como cada refresh emite um novo refresh token com TTL cheio (rotação em saveRefreshToken), a sessão se renova para sempre. Desativar o usuário (UserService.updateUser, user.setActive(false)) ou o tenant (TenantService.setActive(false)) não revoga refresh tokens em lugar nenhum do código, então a única barreira seria essa revalidação — que não existe. Pior no caminho PLATFORM_ADMIN: loginAsPlatformAdmin não faz nenhuma checagem, então um platform admin desativado retém acesso cross-tenant perpétuo.
- **Cenário de falha:** 1) Admin desativa o usuário X (PATCH user, active=false). 2) X ainda possui um refresh token válido (TTL não expirado). 3) X chama POST /api/v1/auth/refresh — recebe novo access token + novo refresh token com TTL cheio. 4) Repete o passo 3 indefinidamente: a desativação nunca surte efeito. Mesmo cenário para tenant suspenso por inadimplência: todos os usuários do tenant continuam operando.
- **Correção:** Em refresh(), após carregar o User, lançar IllegalArgumentException se !user.isActive(); em loginAsTenantUser, validar também Tenant.isActive(). Adicionalmente, chamar refreshTokenRepository.revokeAllByUserId(userId) quando UserService desativar um usuário (idealmente via listener, seguindo o padrão do projeto).

#### ✅ RESOLVIDO · P1 · Rotação do refresh token com read-then-write não atômico — race permite reutilização concorrente do mesmo token

`auth/application/service/AuthService.java:123` · _Bug/Correção_

> ✅ **Resolvido em `fix/concurrency-followups`** (PR #14, 2026-07-09) — revoke atômico `revokeIfActive` (`UPDATE ... SET revoked=true WHERE token_hash=? AND revoked=false`); só uma `/refresh` concorrente atualiza 1 linha, as demais recebem 0 e são rejeitadas (também rejeita replay de token já revogado). Teste `RefreshTokenRotationTest`.

- **Problema:** refresh() faz findByTokenHash (linha 112), checa isRevoked() em memória (linha 115) e só depois seta revoked=true e salva (linhas 123-124). Sob READ_COMMITTED (default do Postgres), duas requisições concorrentes com o MESMO refresh token passam ambas pela checagem antes de qualquer commit: ambas 'rotacionam' e ambas recebem pares de tokens novos e válidos. A entidade RefreshToken não tem @Version (sem lock otimista) e não há UPDATE condicional. Isso quebra a garantia de single-use da rotação: um atacante que roubou o token pode usá-lo em corrida com o cliente legítimo e ambos obtêm sessões válidas, sem qualquer sinal de comprometimento.
- **Cenário de falha:** Atacante captura o refresh token do usuário e dispara POST /auth/refresh no mesmo instante em que o app legítimo renova. As duas transações leem revoked=false, as duas emitem novos access+refresh tokens. Atacante fica com uma sessão renovável em paralelo, indistinguível da legítima.
- **Correção:** Substituir por revogação atômica: @Modifying @Query("UPDATE RefreshToken r SET r.revoked = true WHERE r.tokenHash = :hash AND r.revoked = false") retornando int; se o update afetar 0 linhas, rejeitar. Alternativa: @Version na entidade e tratar OptimisticLockException.

### `config`

#### ✅ RESOLVIDO · P1 · Rotas públicas /tenants/slug/** e /tenants/domain/** expõem TenantResponse completo (CNPJ, endereço, e-mail, ownerId) sem autenticação

`config/SecurityConfig.java:38` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/public-tenant-response-leak`** (PR #23, 2026-07-10) — mesmo fix do achado-irmão do módulo `account`: as rotas seguem `permitAll` (necessárias p/ white-label), mas agora servem só o `PublicTenantResponse` de branding. Ver a nota no achado de `account/api/TenantController.java`.

- **Problema:** O `permitAll` de `/api/v1/tenants/slug/**` e `/api/v1/tenants/domain/**` (SecurityConfig.java:38-39) existe para whitelabel (logo, cor, nome), mas os handlers públicos `TenantController.getBySlug/getByDomain` (account/api/TenantController.java:48-57) devolvem o `TenantResponse` integral: `cnpj`, `phone`, `email`, endereço completo, `emailFromAddress`, `ownerId` (UUID do usuário dono), `whatsappWabaId` e `whatsappFlowId`. Compare com `PublicController.getUnitBySlug`, que corretamente usa um DTO reduzido (`UnitPublicResponse` com id/slug/name/logo/cor). Qualquer anônimo pode enumerar slugs e coletar dados cadastrais/PII de todas as operadoras, além do WABA ID (útil para engenharia social contra a integração WhatsApp). Os segredos em si (access token/app secret) não vazam — só flags — mas a superfície pública devolve muito mais do que branding.
- **Cenário de falha:** Atacante itera `GET /api/v1/tenants/slug/{palavras-comuns}` sem token → recebe CNPJ, telefone, e-mail, endereço completo, ownerId e whatsappWabaId de cada operadora → base para phishing direcionado/spoofing de remetente (emailFromAddress) e enumeração de tenants da plataforma.
- **Correção:** Criar um `TenantPublicResponse` (id, slug, name, logoUrl, primaryColor, customDomain) e retorná-lo nos endpoints públicos por slug/domínio, mantendo o TenantResponse completo apenas nas rotas autenticadas com validateAccess.

### `customer`

#### ✅ RESOLVIDO · P1 · Escopo do upsert (por unidade) diverge da unicidade do banco (por tenant): criar cliente existente em outra unidade sempre falha com 409

`customer/application/service/CustomerService.java:47` · _Bug/Correção_

> ✅ **Resolvido em `fix/customer-identity-cluster`** (PR #24, 2026-07-10) — decisão de produto: identidade do associado é **por tenant** (casa com os índices `idx_customers_tenant_email/cpf`). O dedup migrou p/ `findByEmailAndTenantId`/`findByCpfAndTenantId`; `findOrCreateByEmail` (cotação) reencontra o associado em qualquer unidade da operadora, desbloqueando o fluxo multi-unidade. `QuotationService.findCustomerOrThrow` passou a buscar por tenant (`findByIdAndTenantId`) para referenciar o associado cross-unidade sem quebrar.

- **Problema:** O dedup do create() busca por findByEmailAndUnitId/findByCpfAndUnitId (escopo unidade), mas as constraints reais são por TENANT: V12__create_customers_table.sql cria idx_customers_tenant_email UNIQUE em (tenant_id, lower(email)) e idx_customers_tenant_cpf UNIQUE em (tenant_id, cpf). Para um tenant com múltiplas unidades, um cliente já cadastrado na unidade 1 não é encontrado pelo lookup da unidade 2, o serviço tenta INSERT e o Postgres rejeita. Como QuotationService.create (linha 78) usa customerService.findOrCreateByEmail, a criação de cotação na unidade 2 para um associado existente na unidade 1 também quebra — fluxo de negócio central inutilizado para tenants multi-unidade.
- **Cenário de falha:** Tenant T tem unidades U1 e U2; joao@x.com existe em U1. POST /tenants/T/units/U2/customers (ou criação de cotação em U2 com esse e-mail) → findByEmailAndUnitId(email, U2) vazio → INSERT → violação de idx_customers_tenant_email → DataIntegrityViolationException → 409 'Registro já existe ou restrição violada', sem caminho de contorno pela API.
- **Correção:** Alinhar os dois escopos: ou o dedup passa a ser por tenant (findByEmailAndTenantId, movendo o cliente/ou associando à nova unidade), ou as constraints passam a ser por (unit_id, ...) via nova migration V38 — decisão de produto, mas hoje os dois lados se contradizem.

#### ✅ RESOLVIDO · P1 · CPF persistido sem normalização (digitsOnly), quebrando dedup, unicidade e busca

`customer/application/service/CustomerService.java:44` · _Bug/Correção_

> ✅ **Resolvido em `fix/customer-identity-cluster`** (PR #24, 2026-07-10) — `create`/`update`/`findOrCreateByEmail` gravam `digitsOnly(blankToNull(cpf))`; migration **V41** normaliza os CPFs existentes p/ só-dígitos (à prova de colisão: só onde não gera duplicata no tenant). Dedup por CPF e `searchByUnitId` passam a casar formatações diferentes.

- **Problema:** create() e update() (linha 115) gravam o CPF apenas com blankToNull (trim), enquanto o telefone recebe digitsOnly. O CPFValidator aceita tanto '123.456.789-09' quanto '12345678909' (valida sobre digitsOnly), então as duas formas chegam ao banco como strings distintas. Consequências: (1) o dedup findByCpfAndUnitId (linha 49) não casa formatações diferentes → o mesmo associado vira duas linhas, e o índice único idx_customers_tenant_cpf não impede porque compara a string crua; (2) searchByUnitId (CustomerRepository.java:29, c.cpf LIKE %:search%) não encontra o cliente quando o operador digita só dígitos e o registro foi salvo formatado (ou vice-versa).
- **Cenário de falha:** Vendedor cria cliente com CPF '123.456.789-09'; depois outro fluxo (ex.: cotação via WhatsApp) envia '12345678909' com e-mail diferente → dedup por CPF falha → dois registros do mesmo associado no mesmo tenant, e a busca por '12345678909' não retorna o primeiro registro.
- **Correção:** Aplicar digitsOnly(blankToNull(request.cpf())) em create/update (coluna VARCHAR(14) comporta os 11 dígitos) e criar migration para normalizar os CPFs existentes antes de confiar no índice único.

#### ✅ RESOLVIDO · P1 · POST /customers faz upsert silencioso: sobrescreve nome/telefone/CPF e endereço principal de cliente existente retornando 201

`customer/application/service/CustomerService.java:52` · _Bug/Correção_

> ✅ **Resolvido em `fix/customer-identity-cluster`** (PR #24, 2026-07-10) — `create()` deixou de ser upsert: se já existe associado no tenant (por e-mail ou CPF), rejeita com **409** (`DataIntegrityViolationException`) em vez de sobrescrever a PII. A semântica find-or-create fica restrita a `findOrCreateByEmail` (cotação), que já é não-destrutiva (P0 do PR #5). Teste `CustomerServiceCreateTest`.

- **Problema:** O endpoint de criação (CustomerController.java:29-39, sempre 201 CREATED) na verdade é um upsert: se achar cliente pelo e-mail OU CPF na unidade, substitui name, email, phone, cpf e TODO o endereço principal (updateMainAddress, linhas 193-207) pelos dados do request, sem qualquer confirmação, merge ou trilha (não há evento/auditoria no módulo). A semântica find-or-create existe para o fluxo de cotação (findOrCreateByEmail, linha 80, usado por QuotationService), mas vazou para o endpoint público de criação. Detalhe extra: se o match for por CPF, o e-mail do cliente existente é trocado pelo do request.
- **Cenário de falha:** SELLER cadastra 'novo' cliente reutilizando por engano o e-mail de um associado existente da unidade → o cadastro original (nome, telefone, CPF e endereço principal usado em contratos ativos) é sobrescrito silenciosamente; a API responde 201 como se fosse registro novo e não há como recuperar os dados antigos.
- **Correção:** Separar as semânticas: POST /customers deve falhar com 409/400 quando e-mail/CPF já existirem (deixando o PUT para atualizar), e o comportamento upsert ficar restrito a findOrCreateByEmail — que idealmente só preenche campos vazios em vez de sobrescrever. No mínimo, retornar 200 e publicar evento de auditoria quando atualizar registro existente.

#### ✅ RESOLVIDO · P1 · Múltiplos endereços main=true possíveis (sem constraint + race), derrubando getById e a listagem inteira da unidade com 500

`customer/application/service/CustomerService.java:103` · _Bug/Correção_

> ✅ **Resolvido em `fix/customer-identity-cluster`** (PR #24, 2026-07-10) — migration **V41** deduplica os endereços main legados e cria `CREATE UNIQUE INDEX idx_customer_addresses_one_main ON customer_addresses(customer_id) WHERE main`. Defensivamente: `list()` usa `toMap(..., (a,b)->a)` e `findMainAddress` usa `findFirstByCustomerIdAndMainTrueOrderByCreatedAtDesc`. Testes `CustomerAddressMainIndexTest` (índice único+parcial existe) + suíte. Removido o `updateMainAddress` (morto após o create deixar de fazer upsert).

- **Problema:** Não existe índice único parcial em customer_addresses(customer_id) WHERE main (V13 só cria índice comum), e updateMainAddress faz check-then-act sem lock: duas requisições concorrentes de create() para o mesmo cliente existente sem endereço main (findMainAddress → null nas duas) inserem dois registros main=true. A partir daí: (1) findByCustomerIdAndMainTrue retorna Optional e o Spring Data lança IncorrectResultSizeDataAccessException → 500 em getById/update/create; (2) em list(), Collectors.toMap (linha 103) sem merge function lança IllegalStateException 'Duplicate key' → 500 na listagem de TODOS os clientes da unidade — um único cliente corrompido quebra a tela principal.
- **Cenário de falha:** Duas cotações WhatsApp simultâneas para o mesmo associado (que ainda não tem endereço main) chamam findOrCreateByEmail → ambas passam pelo findMainAddress null → dois endereços main=true. Depois disso GET /customers da unidade retorna 500 permanente até intervenção manual no banco.
- **Correção:** Migration com CREATE UNIQUE INDEX ... ON customer_addresses(customer_id) WHERE main; defensivamente usar toMap com merge function ((a, b) -> a) na listagem e trocar findByCustomerIdAndMainTrue por findFirstByCustomerIdAndMainTrueOrderByCreatedAtDesc.

### `dashboard`

#### ✅ RESOLVIDO · P1 · SELLER vê métricas do tenant inteiro e performance de todos os vendedores (sem ownedBySeller)

`dashboard/api/DashboardController.java:26` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/dashboard-seller-scope`** (PR #22, 2026-07-10) — quando o usuário é SELLER, `getDashboard` resolve o `sellerId` e escopa tudo ao próprio vendedor: `buildSellerOverview`/`buildSellerQuotationStats`/`buildSellerSinistroStats` (novos counts por vendedor) e `buildSellerPerformance` limitado à própria linha. Novos counts sem schema (derived + `@Query` via `contract.seller`). Teste `DashboardServiceSellerScopeTest`.

- **Problema:** O endpoint permite `hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')` mas o handler não recebe `@AuthenticationPrincipal CustomUserDetails` e o DashboardService não aplica nenhum escopo por role. O invariante do projeto exige que SELLER seja restrito aos próprios registros (`DataScopeSpecs.ownedBySeller`), como feito em QuotationService.list (linhas 140-144: `if ("SELLER".equals(userDetails.getRole())) spec.and(ownedBySeller(...))`). No dashboard, um SELLER recebe: overview do tenant inteiro, cotações/sinistros agregados de todas as unidades (basta omitir `unitId`), e a lista `sellers[]` (DashboardService.buildSellerPerformance, L128-175) com nome, cotações atribuídas, convertidas, taxa de conversão, meta e progresso de meta de TODOS os vendedores do tenant. O mesmo vale para MANAGER: os `unit_ids` do JWT são ignorados, permitindo visão tenant-wide.
- **Cenário de falha:** Vendedor autenticado chama GET /api/v1/tenants/{seuTenant}/dashboard sem unitId e obtém os números comerciais consolidados da operadora e as metas/performance individuais de cada colega — dados que, pelo modelo de autorização do próprio sistema (QuotationController/Service), ele não pode ver nem via listagem de cotações.
- **Correção:** Injetar CustomUserDetails no handler e passá-lo ao service. Para SELLER: restringir overview/stats aos registros do próprio seller (resolver sellerId via findByUserIdAndTenantId como em QuotationService.resolveSellerIdOrThrow) e retornar apenas a própria SellerPerformance. Para MANAGER: restringir unitId aos unit_ids do JWT e proibir a visão tenant-wide (unitId nulo) ou agregá-la só sobre suas units.

### `financial`

#### ✅ RESOLVIDO · P1 · unitId do path não é validado contra o tenant em list/getById/updateStatus — IDOR entre unidades e entre tenants

`financial/application/service/FinancialEntryService.java:112` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — todos os handlers do `FinancialEntryController` (`create`/`list`/`getById`/`updateStatus`) migrados para `validateUnitAccess(tenantId, unitId)`, que amarra `unitId` ao tenant (`UnitRepository.existsByIdAndTenantId`) e restringe MANAGER/SELLER ao claim `unit_ids`.

- **Problema:** O controller chama tenantAccessValidator.validateAccess(tenantId), mas o service de leitura/escrita recebe apenas unitId e escopa somente por ele (DataScopeSpecs.inUnit e findByIdAndUnitId). Em nenhum momento list(), getById() e updateStatus() verificam que a Unit do path pertence ao tenant do JWT — o próprio módulo é inconsistente: create() valida via findUnitOrThrow(unitId, tenantId) (linha 48), mas os outros três handlers não. Também não há qualquer enforcement do claim unit_ids do JWT (JwtTokenProvider o emite, mas nada o consome), então um MANAGER da unidade X lê e altera lançamentos da unidade Y do mesmo tenant. Viola diretamente o invariante do CLAUDE.md: 'NUNCA confiar em tenantId/unitId do path sem validar'.
- **Cenário de falha:** Usuário MANAGER do tenant A (JWT tenant_id=A) chama PUT /api/v1/tenants/{A}/units/{unitId-do-tenant-B}/financial-entries/{entryId}/status com {"status":"CANCELADO","cancellationReason":"..."}. validateAccess(A) passa (path tenant == JWT tenant); findByIdAndUnitId(entryId, unitId-B) encontra o lançamento do tenant B e o cancela — escrita cross-tenant em dado financeiro. Variante mais fácil: MANAGER da unidade X do próprio tenant lista/paga/cancela lançamentos da unidade Y trocando o unitId na URL.
- **Correção:** Passar tenantId ao service e resolver a entidade com escopo composto (findByIdAndUnitIdAndTenantId, ou validar a Unit contra o tenant como create() já faz), e/ou validar unitId contra o claim unit_ids do JWT no TenantAccessValidator (ex.: validateAccess(tenantId, unitId)). Observação: ContractController/ContractService têm o mesmo padrão — corrigir de forma transversal.

### `pricing`

#### ✅ RESOLVIDO · P1 · Faixas sobrepostas são aceitas em create/update, mas findMatchingRule retorna Optional — cotação quebra com 500

`pricing/domain/repository/PricingRuleRepository.java:25` · _Bug/Correção_

> ✅ **Resolvido em `fix/quotation-pricing-integrity`** (PR #29, 2026-07-10) — `PricingRuleService.create`/`update` validam sobreposição via `findOverlapping` (faixas ativas da mesma unit+categoria com `rangeMin < novoMax AND rangeMax > novoMin`, `excludeId` no update) → **400** em vez de aceitar. Defesa extra: `findMatchingRule` passou a usar `findMatchingRules` (List, `ORDER BY rangeMin`) e pega a primeira — dado legado ambíguo não estoura mais `IncorrectResultSizeDataAccessException`→500 na cotação. Sem migration (validação app-level, não `EXCLUDE gist`). Teste `PricingRuleServiceTest`.

- **Problema:** create() (PricingRuleService.java:46) e update() (linha 75) validam apenas rangeMin < rangeMax de cada regra isolada; não há checagem de sobreposição com outras regras ativas da mesma unit+categoria, nem constraint de exclusão na migration V21. Porém findMatchingRule é uma @Query que retorna Optional<PricingRule>: se duas regras ativas casam o mesmo fipeValue, o Spring Data lança IncorrectResultSizeDataAccessException, que não é mapeada no GlobalExceptionHandler (cai no handler genérico Exception → 500). Os consumidores são o fluxo de cotação (VehicleLookupService:108) e o WhatsApp Flow (WhatsAppFlowsExchangeService:161).
- **Cenário de falha:** Admin cadastra para a mesma unidade/categoria NORMAL as regras [0, 50000) e [30000, 80000) — ambas aceitas. Uma consulta de placa com fipeValue=40000 faz findMatchingRule retornar 2 linhas → IncorrectResultSizeDataAccessException → HTTP 500 na cotação e erro no Flow do WhatsApp, derrubando a jornada self-service até alguém corrigir as regras manualmente.
- **Correção:** Validar sobreposição em create/update (query por unit+categoria+ativo com intervalos que se intersectam → IllegalArgumentException/400) e/ou adicionar EXCLUDE USING gist no Postgres; alternativamente mudar findMatchingRule para retornar List com ORDER BY e pegar a primeira, tratando o caso ambíguo explicitamente.

### `quotation`

#### ✅ RESOLVIDO · P1 · SELLER pode aprovar/rejeitar/converter qualquer cotação — updateStatus sem ownedBySeller e mais permissivo que os módulos irmãos

`quotation/api/QuotationController.java:75` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/seller-scope-rbac-batch`** (PR #21, 2026-07-10) — `updateStatus` passou a carregar a cotação via `findQuotationScopedOrThrow` (`inUnit` + `hasId` + `ownedBySeller` quando SELLER), exatamente como `getById` (que foi refatorado p/ reusar o helper). SELLER que tenta mudar status de cotação de outro vendedor recebe 404. Controller passa `@AuthenticationPrincipal`. Teste `QuotationServiceScopeTest`.

- **Problema:** `updateStatus` tem `@PreAuthorize("hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')")` e o método do service (QuotationService.updateStatus, linha 169) nem recebe `userDetails` — nenhum escopo `ownedBySeller` é aplicado, ao contrário de `list`/`getById` no mesmo service. Isso viola o invariante "SELLER é adicionalmente restrita aos próprios registros" e destoa dos módulos irmãos: `ContractController.updateStatus` (linha 60) e `SinistroController.updateStatus` (linha 86) restringem a OWNER/ADMIN/MANAGER.
- **Cenário de falha:** Um SELLER cria uma cotação (auto-atribuída), e em seguida chama `PUT /quotations/{id}/status` com APPROVED e depois CONVERTED — aprova a própria venda e gera contrato sem passar por nenhum MANAGER. Também pode rejeitar/aprovar cotações de colegas da unidade (os IDs vêm da listagem, que para SELLER só mostra as próprias, mas IDs vazam por outros canais e o endpoint não checa dono).
- **Correção:** Remover 'SELLER' do @PreAuthorize de updateStatus (alinhando com Contract/Sinistro), ou, se SELLER precisar transicionar, passar `userDetails` ao service e aplicar `ownedBySeller(resolveSellerIdOrThrow(...))` na carga da entidade, restringindo quais transições um SELLER pode executar.

#### ✅ RESOLVIDO · P1 · Expiração da cotação nunca é aplicada — status EXPIRED é código morto e cotação vencida pode ser aprovada/convertida

`quotation/application/service/QuotationService.java:206` · _Bug/Correção_

> ✅ **Resolvido em `fix/quotation-pricing-integrity`** (PR #29, 2026-07-10) — `updateStatus` rejeita transições de **avanço** (APPROVED/CONVERTED) quando `expiresAt < now` (→ 400 "Cotação expirada"), fechando o cenário de aprovar/converter cotação vencida com FIPE defasado. REJECTED segue permitido. Teste `QuotationServiceScopeTest`. Nota: marcar PENDING vencidas como `EXPIRED` via `@Scheduled` (cosmético, não exploitável) fica como enhancement opcional.

- **Problema:** `expiresAt` é gravado como now()+7 dias na criação (linha 120) e `QuotationStatus.EXPIRED` existe no enum e no CHECK da migration V23, mas nenhum código no repositório jamais seta EXPIRED (grep no projeto inteiro: só o enum e o CHECK) — não há scheduler nem verificação. `validateStatusTransition` (linha 206) e `updateStatus` (linha 169) ignoram completamente `expiresAt`, então PENDING→APPROVED→CONVERTED continua válido para sempre.
- **Cenário de falha:** Cotação criada em janeiro com FIPE de janeiro fica PENDING; em julho um usuário a aprova e converte — o contrato nasce com mensalidade/adesão calculadas sobre valor FIPE de 6 meses atrás, violando a regra de negócio documentada de expiração em 7 dias.
- **Correção:** Em `updateStatus`, antes de validar a transição, rejeitar (IllegalArgumentException → 400) transições de avanço quando `expiresAt.isBefore(OffsetDateTime.now())`, e/ou criar um job @Scheduled que marca PENDING vencidas como EXPIRED (publicando o evento para auditoria). Se a expiração for abandonada, remover o status e a coluna para não enganar.

### `seller`

#### ✅ RESOLVIDO · P1 · Criação de vendedor com e-mail já existente vaza nome/telefone de usuário de outro tenant e concede role silenciosamente

`seller/application/service/SellerService.java:88` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/seller-module-p1`** (PR #30, 2026-07-10) — decisão do usuário: **rejeitar** (não reaproveitar). `doCreate` deixou de reutilizar um `User` existente; se o e-mail já pertence a alguém, lança erro **genérico** ("Não foi possível criar o vendedor com os dados informados") sem ecoar `fullName`/`phone` — fim do vazamento de PII cross-tenant, da concessão silenciosa de role SELLER e da senha ignorada. O 409 "já existe vendedor neste tenant" é mantido (informação legítima do próprio tenant). Vendedor só é criado para User novo (senha do request sempre aplicada). Teste `SellerServiceTest`.

- **Problema:** doCreate busca User globalmente por e-mail (userRepository.findByEmail, linha 88, sem escopo de tenant). Se o usuário já existe em OUTRO tenant, ele é reaproveitado: a senha, o nome e o telefone enviados no request são silenciosamente ignorados, o usuário ganha role SELLER no tenant do chamador (linhas 105-112) sem qualquer consentimento, e toResponse (linhas 244-249) devolve user.getFullName() e user.getPhone() do usuário real — dados pessoais pertencentes a outro tenant.
- **Cenário de falha:** ADMIN do tenant A faz POST /api/v1/tenants/{A}/sellers com email de qualquer usuário da plataforma (ex.: OWNER do tenant B) e uma senha qualquer. Resposta 201 revela o nome completo e o telefone reais do usuário do tenant B (oráculo de enumeração + vazamento de PII cross-tenant), e o usuário do tenant B passa a ter role SELLER no tenant A sem saber. Além disso, o admin acredita que definiu a senha do vendedor, mas a senha antiga do usuário permanece.
- **Correção:** Ao encontrar um User existente, exigir fluxo explícito de convite (ou ao menos rejeitar com erro genérico sem ecoar dados do usuário). Nunca retornar fullName/phone de um User pré-existente na resposta de criação; validar/atualizar dados apenas para usuários recém-criados.

#### ✅ RESOLVIDO · P1 · GET /units/{unitId}/sellers sem @PreAuthorize expõe e-mails e telefones de vendedores a qualquer role, inclusive SELLER

`account/api/UnitController.java:108` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `ce6650a`** (branch `fix/idor-unit-access`, 2026-07-08) — adicionado `@PreAuthorize("hasAnyRole('OWNER','ADMIN','MANAGER')")` ao `listSellers` (SELLER não vê mais e-mail/telefone de vendedores) e o handler passou a chamar `validateUnitAccess(tenantId, unitId)`, amarrando `unitId` ao tenant.

- **Problema:** O endpoint listSellers (linhas 107-113) chama sellerService.listByUnit mas é o único endpoint de vendedores sem @PreAuthorize — todos os demais do módulo exigem OWNER/ADMIN(/MANAGER), e o equivalente SellerController.list exige hasAnyRole('OWNER','ADMIN','MANAGER'). Com method security habilitada mas sem anotação, basta estar autenticado no tenant. SellerResponse inclui email, phone, assignmentCount e deactivationReason.
- **Cenário de falha:** Usuário com role SELLER (que não pode chamar GET /tenants/{id}/sellers, 403) chama GET /api/v1/tenants/{tenantId}/units/{unitId}/sellers e recebe 200 com a lista completa de vendedores da unidade, incluindo e-mails e telefones pessoais — bypass do RBAC pretendido para o mesmo recurso.
- **Correção:** Adicionar @PreAuthorize("hasAnyRole('OWNER','ADMIN','MANAGER')") ao endpoint, alinhado ao SellerController.list.

#### ✅ RESOLVIDO · P1 · updateUnits de seller INACTIVE/VACATION viola UNIQUE(seller_id, unit_id) por ordem de flush do Hibernate (INSERT antes de DELETE)

`seller/application/service/SellerService.java:207` · _Bug/Correção_

> ✅ **Resolvido em `fix/seller-module-p1`** (PR #30, 2026-07-10) — `sellerUnitAssignmentRepository.flush()` logo após `deleteAllBySellerId` força os DELETEs antes dos INSERTs dos mesmos pares (seller, unit), fechando a colisão de `UNIQUE(seller_id, unit_id)` no caminho não-ACTIVE (que pulava o auto-flush do `findMaxRoundRobinPositionByUnitId`). Teste `SellerServiceTest` (ordem delete→flush→insert).

- **Problema:** updateUnits chama deleteAllBySellerId (delete derivado, adiado para o flush) e em seguida persiste novos assignments para os mesmos pares (seller, unit). O Hibernate executa INSERTs antes de DELETEs no flush. No caminho ACTIVE o bug é mascarado porque findMaxRoundRobinPositionByUnitId (JPQL) força auto-flush dos DELETEs antes dos persists; mas para seller INACTIVE/VACATION o ternário (linhas 211-213) pula a query, nenhum flush intermediário ocorre, e no commit o INSERT do par (seller_id, unit_id) ainda existente colide com a constraint UNIQUE da migration V19.
- **Cenário de falha:** Vendedor em VACATION está atribuído à unidade U1. Admin chama PUT /sellers/{id}/units com unitIds=[U1, U2] (mantendo U1 e adicionando U2). No commit: INSERT (seller,U1) executa antes do DELETE do assignment antigo → DataIntegrityViolationException → 409, e a atualização de unidades falha sempre para sellers não-ativos que mantêm alguma unidade.
- **Correção:** Após deleteAllBySellerId, chamar sellerUnitAssignmentRepository.flush() (ou usar @Modifying @Query com clearAutomatically), ou fazer diff dos assignments em vez de delete-all + recreate.

### `shared`

#### ✅ RESOLVIDO · P1 · E-mail placeholder fixo "lead@semcadastro.com" colapsa todos os leads sem e-mail em um único Customer, sobrescrevendo dados uns dos outros

`shared/api/PublicController.java:76` · _Bug/Correção_

> ✅ **Resolvido em `fix/lead-fipe-integrity`** (PR #32, 2026-07-10) — placeholder passou a ser **único por lead**: `lead+{uuid}@semcadastro.com`. Cada lead sem e-mail vira um Customer próprio (o find-or-create não casa mais o registro do lead anterior). A sobrescrita de dados já tinha sido eliminada no PR #24 (find-or-create não-destrutivo por tenant); este fecha o colapso num único registro.

- **Problema:** Quando o lead não informa e-mail, o controller injeta o e-mail fixo "lead@semcadastro.com". Como CustomerService.create faz upsert por (email, unitId), o segundo lead sem e-mail da mesma unidade encontra o customer do primeiro e sobrescreve name/phone/cpf dele. Todas as cotações públicas sem e-mail da unidade ficam penduradas em um único registro de Customer cujos dados são sempre os do último lead.
- **Cenário de falha:** Lead A (João, tel X) cria cotação sem e-mail → Customer "João" criado. Lead B (Maria, tel Y) cria cotação sem e-mail → mesmo Customer é renomeado para "Maria"/tel Y. A cotação de João agora aponta para um cliente chamado Maria; o vendedor liga para Y achando que é o dono da cotação de João.
- **Correção:** Gerar e-mail placeholder único por lead (ex. lead+{uuid}@semcadastro.com) ou permitir email NULL no fluxo de lead e pular o lookup por e-mail quando ausente.

#### ✅ RESOLVIDO · P1 · Endpoint público de cotação confia em valores de preço enviados pelo cliente (monthlyFee, adesao, fipeValue)

`shared/api/PublicController.java:86` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `5ca6e6a`** (PR #6, `fix/public-quotation-pricing`, 2026-07-09) — `createQuotation` recomputa tudo no servidor via `VehicleLookupService.lookup(placa)` (FIPE + blacklist + limite + regra) e monta a cotação a partir do `VehicleResponse`/`PricingCalculationResult` autoritativos, ignorando valores do payload; lookup falho → 400. `PublicQuotationRequest` enxugado (removidos fipeValue/monthlyFee/adesao/etc.; +`clientCategory` opcional) — não dá mais para injetar preço. Teste `PublicControllerTest`.

- **Problema:** createQuotation repassa request.monthlyFee(), adesao(), adesaoComDesconto() e fipeValue() direto para QuotationService.create, que persiste esses valores na Quotation sem recalcular. O fluxo esperado é: lookupVehicle calcula o preço no servidor (PricingRuleService) e o cliente devolve os números — mas nada valida que os números devolvidos são os calculados. Qualquer pessoa pode POSTar uma cotação com monthlyFee=0.01 e fipeValue arbitrário.
- **Cenário de falha:** Lead malicioso envia monthlyFee=0.01 e adesao=0.01. A cotação entra PENDING com esses valores; se o aprovador não conferir manualmente contra a tabela (a UI exibe os valores persistidos como se fossem calculados), a cotação vira contrato com mensalidade de 1 centavo.
- **Correção:** No endpoint público, recalcular o pricing no servidor (reutilizar VehicleLookupService/PricingRuleService) a partir de placa/categoria/fipe, ignorando os valores monetários do payload — ou validar que batem com o cálculo antes de persistir.

#### ✅ RESOLVIDO · P1 · PLATFORM_ADMIN recebe apenas ROLE_PLATFORM_ADMIN e é bloqueado (403) por todo @PreAuthorize do sistema — invariante "cruza tenants" quebrada

`shared/security/CustomUserDetails.java:28` · _Bug/Correção_

> ✅ **Resolvido em `cb5fa95`** (PR #3, branch `fix/platform-admin-role-hierarchy`, 2026-07-09) — registrado um bean `RoleHierarchy` no `SecurityConfig` (`PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER`). No Spring Security 7.0.3 basta publicar o bean (method security auto-detecta), então `ROLE_PLATFORM_ADMIN` passa a implicar todos os papéis de tenant e o bypass do `TenantAccessValidator` fica alcançável em todo endpoint anotado. **Verificado em runtime:** JWT com `role=PLATFORM_ADMIN` (só `ROLE_PLATFORM_ADMIN`) recebeu HTTP 200 em `GET /audit-logs` (`hasAnyRole('OWNER','ADMIN')`).

- **Problema:** getAuthorities() retorna SOMENTE ROLE_PLATFORM_ADMIN quando platformAdmin=true, descartando o tenant role. Não existe RoleHierarchy no projeto (grep confirma) e NENHUM @PreAuthorize do código inclui 'PLATFORM_ADMIN' (todos são hasAnyRole('OWNER','ADMIN',...)). Resultado: o TenantAccessValidator (linha 15) tem um bypass explícito para platform admin cruzar tenants, mas o method security nega o acesso antes — o bypass é inalcançável em qualquer endpoint anotado. O invariante do CLAUDE.md ("PLATFORM_ADMIN cruza tenants") só funciona nos poucos endpoints sem @PreAuthorize (ex. FileController.upload).
- **Cenário de falha:** Platform admin autenticado chama GET /api/v1/tenants/{qualquer}/units/{u}/quotations (hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')) → AccessDeniedException → 403, apesar de o TenantAccessValidator permitir. Suporte da plataforma não consegue operar nenhum tenant.
- **Correção:** Ou registrar um bean RoleHierarchy (PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER), ou fazer getAuthorities() retornar ROLE_PLATFORM_ADMIN + ROLE_{role}, ou padronizar 'PLATFORM_ADMIN' em todos os hasAnyRole. Escolher um mecanismo e aplicar globalmente.

#### ✅ RESOLVIDO · P1 · Catch-all de Exception no GlobalExceptionHandler rebaixa erros 4xx do framework para 500

`shared/exception/GlobalExceptionHandler.java:69` · _Bug/Correção_

> ✅ **Resolvido em `fix/global-exception-handler`** (PR #9, Fix #5, 2026-07-09) — adicionados handlers explícitos: `HttpMessageNotReadable`/`MethodArgumentTypeMismatch`/`ConstraintViolation`/`DateTimeException` → 400, `IllegalStateException` → 409, e `ErrorResponseException` preservando o status das exceções web do Spring (404/405/406/415) que o catch-all rebaixava a 500. Teste `GlobalExceptionHandlerTest`.

- **Problema:** O advice não estende ResponseEntityExceptionHandler nem trata HttpMessageNotReadableException, MethodArgumentTypeMismatchException, MissingServletRequestParameterException, ConstraintViolationException, HttpRequestMethodNotSupportedException e NoResourceFoundException. Como o ExceptionHandlerExceptionResolver roda antes dos resolvers padrão, o @ExceptionHandler(Exception.class) captura todas elas e devolve 500 com log.error — quebrando o contrato de status do próprio projeto e poluindo o Sentry com falsos erros.
- **Cenário de falha:** Cliente autenticado envia JSON malformado em POST /api/v1/tenants/{id}/units/{u}/quotations → HttpMessageNotReadableException → resposta 500 "An unexpected error occurred" (deveria ser 400) + evento de erro no Sentry. Igual para UUID inválido no path (MethodArgumentTypeMismatchException → 500 em vez de 400) e rota inexistente (NoResourceFoundException → 500 em vez de 404).
- **Correção:** Adicionar handlers explícitos (400 para HttpMessageNotReadable/TypeMismatch/MissingParameter/ConstraintViolation, 404 para NoResourceFound, 405 para MethodNotSupported) ou estender ResponseEntityExceptionHandler sobrescrevendo os corpos para ErrorResponse.of(...).

### `sinistro`

#### ✅ RESOLVIDO · P1 · SELLER acessa e anexa documentos de sinistros de outros vendedores (falta ownedBySellerViaContract nos endpoints de documento)

`sinistro/application/service/SinistroService.java:181` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/seller-scope-rbac-batch`** (PR #21, 2026-07-10) — `addDocument`/`downloadDocument`/`findDocumentOrThrow` passaram a carregar o sinistro pai via `findSinistroScopedOrThrow` (`ownedBySellerViaContract` quando SELLER), como `getById`. SELLER que tenta anexar/baixar documento de sinistro de outro vendedor recebe 404. `deleteDocument` não é acessível por SELLER (fica como está). Teste `SinistroServiceScopeTest`.

- **Problema:** list() e getById() aplicam DataScopeSpecs.ownedBySellerViaContract quando o usuário é SELLER (linhas 102-104 e 127-129), mas addDocument (linha 181) e downloadDocument (linha 227) carregam o sinistro apenas com findSinistroOrThrow(sinistroId, unitId), sem restrição de ownership — e o controller permite SELLER nesses dois endpoints (@PreAuthorize com 'SELLER' em SinistroController.java:98 e :111). O invariante do projeto exige que a role SELLER seja restrita aos próprios registros em todas as consultas.
- **Cenário de falha:** SELLER da unidade X obtém o UUID de um sinistro de outro vendedor da mesma unidade (ex.: vazado em log, URL compartilhada, ou iterando IDs conhecidos). GET /sinistros/{id} retorna 404 para ele (getById restringe), mas GET /sinistros/{id}/documents/{docId}/download entrega o laudo/BO/foto do sinistro alheio, e POST /sinistros/{id}/documents permite anexar arquivos arbitrários ao sinistro de outro vendedor — inclusive adulterando evidências de um processo em análise.
- **Correção:** Passar CustomUserDetails para addDocument/downloadDocument e, quando role == SELLER, carregar o sinistro via findOne(inUnit(unitId).and(hasId(sinistroId)).and(ownedBySellerViaContract(sellerId))) — mesmo padrão de getById.

### `vehicle`

#### ✅ RESOLVIDO · P1 · parseFipeValue engole NumberFormatException e devolve BigDecimal.ZERO, propagando valor FIPE zerado para o cálculo de preço

`vehicle/application/service/VehicleLookupService.java:187` · _Bug/Correção_

> ✅ **Resolvido em `fix/lead-fipe-integrity`** (PR #32, 2026-07-10) — `parseFipeValue` retorna **null** (com `log.warn` do valor bruto) em branco/formato inesperado, em vez de `ZERO`; o caller trata `null`/`signum() <= 0` como `FIPE_NOT_FOUND` (→ erro de lookup) antes do pricing. Fim da cotação silenciosa sobre R$ 0,00. Teste `VehicleLookupServiceParseTest`.

- **Problema:** `parseFipeValue` retorna `BigDecimal.ZERO` tanto para string em branco quanto no catch de `NumberFormatException` (linhas 175-177 e 186-188). O chamador (linha 78) não distingue ZERO de valor real: com fipeValue=0 o check de OVER_LIMIT (linha 100) sempre passa, e `findMatchingRule(unitId, category, ZERO)` pode casar uma regra cuja faixa começa em 0 — o lookup então retorna success=true com `calculatePricing` computado sobre R$ 0,00. O erro de parsing é silenciosamente convertido em cotação errada, sem log nem VehicleLookupError.API_ERROR.
- **Cenário de falha:** WDAPI retorna `texto_valor` num formato inesperado (ex.: "Sob consulta", "US$ 12,000.00" ou mudança de layout da API). parseFipeValue devolve ZERO, o veículo passa no limite da categoria, casa a regra de preço com fipe_min=0 e o vendedor apresenta ao associado uma mensalidade calculada sobre valor FIPE R$ 0,00 (ou percentuais zerados), corrompendo a cotação que vira contrato.
- **Correção:** No catch (e para blank), retornar erro explícito: lançar/mapear para `VehicleLookupError.API_ERROR`/`FIPE_NOT_FOUND` com log.warn do valor bruto, em vez de retornar ZERO. No mínimo, tratar `fipeValue.signum() <= 0` como FIPE_NOT_FOUND antes do passo de pricing.

### `whatsapp`

#### ✅ RESOLVIDO · P1 · Validação HMAC fail-open: assinatura é pulada quando o tenant não tem app_secret configurado

`whatsapp/application/service/WhatsAppWebhookService.java:124` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/whatsapp-public-security`** (PR #33, 2026-07-10) — `validateSignature` virou **fail-closed**: sem `app_secret` configurado no tenant, retorna `false` (log.warn) em vez de `true`. Webhook público sem HMAC verificável é rejeitado → não dá mais para forjar `nfm_reply`/mensagens pela conta Meta do tenant. Teste `WhatsAppWebhookSignatureTest`.

- **Problema:** validateSignature retorna true quando appSecret é null/blank (linhas 122-125), violando o invariante 'webhook público valida HMAC-SHA256'. O endpoint /api/v1/public/whatsapp/webhook é permitAll (SecurityConfig:41, via /api/v1/public/**) e a Unit/Tenant são resolvidos a partir do phone_number_id do próprio body atacante-controlado (linha 54-55). whatsapp_app_secret é coluna nullable (V34) — qualquer tenant com Unit.whatsappEnabled=true mas app_secret ainda não configurado fica totalmente forjável.
- **Cenário de falha:** Atacante descobre/enumera um phone_number_id de uma unit habilitada cujo tenant não configurou whatsapp_app_secret e faz POST sem assinatura no webhook público: (a) forja nfm_reply com response_json arbitrário criando cotações falsas com preços arbitrários no tenant da vítima; (b) forja mensagens de texto fazendo o sistema disparar Flows/mensagens pela conta Meta do tenant para números arbitrários (spam pago pelo tenant, risco de ban da WABA).
- **Correção:** Fail-closed: se tenant.whatsappAppSecret for null/blank, rejeitar o evento (log.warn e return false). A ativação do WhatsApp de uma unit deveria exigir app_secret configurado no tenant (validação no fluxo de onboarding).

#### ✅ RESOLVIDO · P1 · Valores de precificação e FIPE são round-trip pelo dispositivo do cliente e persistidos sem recomputação server-side

`whatsapp/application/service/WhatsAppFlowCompletionService.java:118` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/whatsapp-public-security`** (PR #33, 2026-07-10) — `buildQuotationRequest` recomputa veículo + pricing **no servidor** via `vehicleLookupService.lookup(placa)` (FIPE/blacklist/limite/regra) e monta a cotação a partir do `VehicleResponse`/`PricingCalculationResult` autoritativos, ignorando `fipe_value`/`mensalidade_raw`/`adesao_raw` do `response_json` (dispositivo do cliente); lookup falho → sem cotação. Mesmo padrão do PR #6 no endpoint HTTP público. Teste `WhatsAppFlowCompletionPricingTest`. _(A tela do exchange é apenas display; o valor persistido agora é sempre autoritativo.)_

- **Problema:** buildQuotationRequest (linhas 112-121) persiste na Quotation os campos fipe_value, mensalidade_raw, participacao_raw, adesao_raw e adesao_desconto_raw vindos do nfm_reply.response_json — dados que originam no dispositivo do usuário final (o Flow devolve ao servidor o que a tela client-side carrega). O mesmo padrão existe no exchange: WhatsAppFlowsExchangeService.handleVeiculoScreen (linha 131/148) recalcula pricing a partir de um fipe_value fornecido pelo cliente, não do valor consultado na FIPE na tela anterior. A entidade WhatsAppFlowSession não armazena nenhum estado server-side (só token/telefone/status), então não há como validar. Agrava: parseBigDecimal cai para BigDecimal.ZERO em valor inválido, criando cotações com FIPE/mensalidade R$ 0,00 silenciosamente.
- **Cenário de falha:** Cliente WhatsApp modificado (ou payload forjado combinado com o fail-open de HMAC) submete fipe_value=1.00 ou mensalidade_raw=0.01 no complete do Flow → Quotation criada no tenant com mensalidade adulterada que aparenta ter sido calculada pelo PricingRuleService; se o vendedor aprovar confiando no valor, o contrato nasce com preço errado.
- **Correção:** Armazenar fipe_value/categoria/pricing calculado na WhatsAppFlowSession (colunas novas via migration) a cada tela do exchange, e no completion recomputar/ler da sessão em vez de confiar no response_json. No mínimo, recalcular pricingRuleService.calculatePricing no completion e rejeitar divergências.

#### ✅ RESOLVIDO · P1 · Conclusão de Flow sem idempotência: status/expiração da sessão não são verificados antes de criar a cotação

`whatsapp/application/service/WhatsAppFlowCompletionService.java:69` · _Bug/Correção_

> ✅ **Resolvido em `fix/whatsapp-flow-session-idempotency`** (PR #18, 2026-07-09) — `process()` reivindica a sessão atomicamente via `completeIfClaimable` (`UPDATE ... SET status=COMPLETED WHERE flow_token=? AND status=PENDING AND expires_at>now AND unit_id=? AND customer_phone=?`, retorna rows). Só uma reentrega da Meta vira PENDING→COMPLETED; expirada/outra unit/telefone = no-op idempotente → sem cotação duplicada. Teste `WhatsAppFlowSessionClaimTest`. **Fecha a correção de causa-raiz #6.** _Follow-up menor: mesma guarda no exchange do Flow (`WhatsAppFlowsExchangeService`)._

- **Problema:** process() só verifica que a sessão existe (findByFlowToken, linhas 68-73) — não verifica session.getStatus() == PENDING nem expiresAt, e também não confere que a sessão pertence à mesma unit/telefone do webhook. A Meta reentrega webhooks (em timeout/5xx ou duplicação); cada reentrega do mesmo nfm_reply cria uma nova Quotation. O mesmo vale no exchange (WhatsAppFlowsExchangeService.process linha 53): sessões EXPIRED/COMPLETED continuam utilizáveis porque findByFlowToken não filtra status — o job expireOldSessions marca EXPIRED mas nada o consulta.
- **Cenário de falha:** Meta reenvia o webhook de conclusão (ex.: timeout na primeira entrega) → segunda chamada encontra a sessão (mesmo COMPLETED) → quotationService.create roda de novo → cotações duplicadas para o mesmo associado/veículo, distorcendo funil e round-robin de vendedores.
- **Correção:** No completion, exigir status == PENDING (e expiresAt > now) e marcar COMPLETED na mesma transação antes de criar a cotação (ou usar findByFlowTokenAndStatus com lock/UPDATE condicional para garantir exatamente-uma conclusão). Validar session.unit.id == unit.id e session.customerPhone == fromPhone.

## 🟡 P2 — Melhoria  (74)

### `account`

#### ✅ RESOLVIDO · P2 · registerWhatsAppFlow lança IllegalStateException (sem handler) → 500 em erro de configuração do usuário, e chama API externa dentro de @Transactional

> ✅ **Resolvido em `fix/security-hardening-batch-p2`** (PR #43, 2026-07-10) — config faltante (WABA/token) agora lança `IllegalArgumentException` → **400** com a mensagem clara (o padrão do projeto p/ regra de negócio). Follow-up de menor impacto: mover a chamada HTTP à Meta (`registerAndUploadFlow`) para fora da `@Transactional`.

`account/application/service/TenantService.java:166` · _Bug/Correção_

- **Problema:** TenantService.registerWhatsAppFlow lança IllegalStateException quando whatsappWabaId/AccessToken não estão configurados (linhas 166 e 169). GlobalExceptionHandler não trata IllegalStateException — cai no handler genérico Exception → 500 'An unexpected error occurred' + log de erro/Sentry, quando o padrão do projeto para regra de negócio é IllegalArgumentException → 400 com a mensagem. Além disso, o método é @Transactional e faz uma chamada HTTP à API da Meta (registerAndUploadFlow) dentro da transação, segurando conexão do pool durante a latência da chamada externa.
- **Cenário de falha:** OWNER chama POST /tenants/{id}/whatsapp/register-flow sem ter configurado a WABA → recebe 500 genérico em vez de 400 com 'Configure whatsappWabaId antes de registrar o Flow'; o erro real fica invisível ao cliente e polui o Sentry. Sob lentidão da Meta, N requisições seguram N conexões de DB.
- **Correção:** Trocar por IllegalArgumentException (padrão 400 do projeto) e mover a chamada externa para fora da transação (buscar dados, chamar Meta, depois salvar flowId em transação curta).

#### ✅ RESOLVIDO · P2 · PLATFORM_ADMIN não consegue buscar tenant desativado: AdminTenantController.getById reusa getById com filtro active=true

> ✅ **Resolvido em `fix/rbac-scope-batch-p2`** (PR #38, 2026-07-10) — novos `TenantService.adminGetById`/`adminDelete` usam `findById` (sem filtro `active`); `AdminTenantController` passou a chamá-los (detalhe e desativação idempotentes sobre tenant inativo). O filtro `active=true` fica só nas rotas de tenant-user (`getById`/`delete`).

`account/api/AdminTenantController.java:43` · _Bug/Correção_

- **Problema:** AdminTenantController.getById delega para tenantService.getById, que usa findByIdAndActive(tenantId, true). Já listAll usa findAll (inclui inativos) e adminUpdate usa findById (sem filtro). Resultado inconsistente: o admin vê o tenant desativado na listagem e consegue reativá-lo via PUT, mas o GET /{tenantId} do detalhe retorna 404. O mesmo vale para DELETE /admin/tenants/{id} sobre tenant já inativo (delete usa findByIdAndActive → 404).
- **Cenário de falha:** PLATFORM_ADMIN desativa um tenant, depois abre a tela de detalhe (GET /api/v1/admin/tenants/{id}) para revisá-lo/reativá-lo → 404 'Tenant not found', embora ele apareça na lista e o PUT funcione.
- **Correção:** Criar um adminGetById usando findById sem filtro de active, mantendo o filtro apenas na rota de tenant-user.

#### ✅ RESOLVIDO · P2 · Listagens do módulo account ignoram escopo por unidade: SELLER enxerga todas as unidades e os dados pessoais de todos os vendedores do tenant

> ✅ **Resolvido** — a parte de PII (vendedores) já fora fechada por Fix #1 (PR #1: `listSellers`/`listSellersWithGoals` com `@PreAuthorize` OWNER/ADMIN/MANAGER + `validateUnitAccess`). Resíduo fechado em `fix/rbac-scope-batch-p2` (PR #38, 2026-07-10): `GET /units` escopa por `unit_ids` p/ MANAGER/SELLER (`listByTenantScoped`), OWNER/ADMIN veem tudo; `GET /units/slug/{slug}` valida a unidade resolvida via `validateUnitAccess`.

`account/api/UnitController.java:108` · _Segurança/Multi-tenant_

- **Problema:** GET /units (linha 53), /units/slug/{slug}, /units/{unitId} e /units/{unitId}/sellers (linha 108) não têm @PreAuthorize — qualquer role autenticada do tenant, inclusive SELLER, acessa. O invariante do projeto exige escopo por unidade (DataScopeSpecs / unit_ids do JWT) e restrição adicional para SELLER, mas nenhum desses endpoints checa se o unitId consultado pertence às unidades do usuário. listSellers expõe e-mail e telefone de vendedores de qualquer unidade.
- **Cenário de falha:** SELLER lotado na unidade A chama GET /tenants/{T}/units/{B}/sellers e obtém nome, e-mail e telefone de todos os vendedores da unidade B — dados que o modelo de escopo por unidade deveria ocultar.
- **Correção:** Adicionar @PreAuthorize apropriado (ex.: listSellers restrito a OWNER/ADMIN/MANAGER) e/ou validar unitId contra os unit_ids do CustomUserDetails para roles não administrativas.

#### ✅ RESOLVIDO · P2 · generateSlug pode produzir slug vazio para nomes sem caracteres latinos

`account/application/service/TenantService.java:211` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — fallback `"tenant"` quando o slug normalizado fica vazio (o caller já garante unicidade com sufixo UUID).

- **Problema:** generateSlug remove tudo que não for [a-z0-9\s-]. Um name @NotBlank composto só de emoji, CJK ou símbolos (ex.: "中文公司" ou "🚗🚗") vira slug "" — o tenant é salvo com slug vazio (coluna NOT NULL aceita string vazia), quebrando o lookup público /tenants/slug/{slug} (path vazio não roteia). O segundo tenant nessas condições vira "-xxxxxxxx" (começando com hífen). O mesmo código está duplicado em UnitService.generateSlug (linha 107).
- **Cenário de falha:** POST /api/v1/tenants com name="中文公司" → 201 com slug=""; o frontend white-label não consegue resolver o tenant por slug e GET /tenants/slug/ retorna 404/405.
- **Correção:** Após normalizar, se o slug ficar vazio usar um fallback (ex.: "tenant-" + 8 chars aleatórios); extrair generateSlug duplicado para util compartilhado.

#### ✅ RESOLVIDO · P2 · whatsappAccessToken e whatsappAppSecret do tenant armazenados em texto claro no banco

`account/domain/entity/Tenant.java:75` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/encrypt-meta-credentials`** (PR #16, 2026-07-09) — cifragem em repouso via `EncryptedStringConverter` (AES-256-GCM, chave `app.encryption.key`←`ENCRYPTION_KEY`), prefixo `enc:` p/ migração transparente; V40 alarga `whatsapp_app_secret`→TEXT. Testes `EncryptionServiceTest`/`TenantCredentialEncryptionTest`.

- **Problema:** O access token da Meta (columnDefinition TEXT, linha 75-76) e o app secret (linha 78-79) — credenciais que permitem enviar mensagens e assinar webhooks em nome do tenant — são persistidos sem criptografia em colunas comuns. O TenantResponse corretamente não os expõe (só flags), mas qualquer dump/backup do banco ou acesso SQL de leitura vaza credenciais ativas de todos os tenants.
- **Cenário de falha:** Backup do Postgres ou credencial read-only comprometida → atacante extrai whatsapp_access_token de todos os tenants e passa a enviar mensagens/ler a WABA das operadoras.
- **Correção:** Criptografar em repouso (AttributeConverter com AES-GCM e chave em env/KMS) ou mover para um secret manager, mantendo no banco só a referência.

#### ✅ RESOLVIDO · P2 · Código morto: UserUnitService.listSellersByUnit nunca é chamado e UnitController injeta UserUnitService sem usar

> ✅ **Resolvido em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — removidos `listSellersByUnit`/`toUserResponse`, o campo `userUnitService` e o import `UserResponse` do `UnitController`, e o finder órfão `findUsersByUnitIdAndTenantIdAndRole` (usado só pelo método morto).

`account/application/service/UserUnitService.java:82` · _Qualidade/Arquitetura_

- **Problema:** listSellersByUnit (linhas 82-89) e o helper toUserResponse (91-96) não têm nenhum call site no projeto — a listagem de vendedores por unidade é servida por SellerService via UnitController. Além disso, UnitController declara o campo userUnitService (linha 36) e importa UserResponse (linha 6) sem usar nenhum dos dois. Código morto que confunde qual é o caminho real de listagem de vendedores.
- **Cenário de falha:** Manutenção futura altera regra de visibilidade de vendedores em SellerService e assume (pela existência do método) que listSellersByUnit também está exposto, gerando divergência de regras entre dois caminhos, um deles inexistente em runtime.
- **Correção:** Remover listSellersByUnit/toUserResponse, o campo userUnitService e o import UserResponse do UnitController.

#### ✅ RESOLVIDO · P2 · POST /api/v1/tenants sem restrição de role: qualquer usuário autenticado (ex.: SELLER) cria tenants ilimitados

`account/api/TenantController.java:32` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/decision-cors-tenant-create-401`** (PR #26, 2026-07-10) — endpoint público removido (decisão do usuário). Era redundante com `AdminTenantController.create` (`POST /api/v1/admin/tenants`), já restrito a `PLATFORM_ADMIN` no nível da classe. Criação de tenant fica exclusivamente pela rota admin.

- **Problema:** TenantController.create não tem @PreAuthorize nem qualquer verificação — qualquer JWT válido (inclusive um SELLER de outra operadora) cria tenants e vira OWNER deles, enquanto existe uma rota administrativa dedicada (AdminTenantController.create, PLATFORM_ADMIN). Se o onboarding self-service não for um requisito explícito, isso permite sprawl de tenants, squatting de slugs de marcas e abuso de recursos por qualquer conta de baixo privilégio.
- **Cenário de falha:** Um SELLER cria via script 10.000 tenants com nomes de operadoras concorrentes, ocupando os slugs públicos (/tenants/slug/{slug}) e inflando o banco; nenhum controle de role ou rate limit impede.
- **Correção:** Se a criação self-service não for intencional, restringir a PLATFORM_ADMIN (removendo a rota pública ou adicionando @PreAuthorize); se for, documentar e adicionar limites (quantidade por usuário, verificação de e-mail).

### `audit`

#### ✅ RESOLVIDO · P2 · Fallback de usuário não autenticado no AuditLogListener viola NOT NULL de user_id e reverte a transação de negócio

> ✅ **Resolvido em `fix/security-hardening-batch-p2`** (PR #43, 2026-07-10) — **decisão (a): suportar ações de sistema.** `audit_logs.user_id` virou nullable (migration **V45** `DROP NOT NULL`, FK mantida) e o `@Column(nullable=false)` foi relaxado na entidade. Eventos publicados sem principal autenticado (jobs `@Scheduled`, fluxo WhatsApp) auditam com `user_id` null + `user_name='SYSTEM'` sem reverter a transição de status. Teste de integração `AuditLogNullUserTest`.

`audit/application/listener/AuditLogListener.java:99` · _Bug/Correção_ · **PLAUSÍVEL**

- **Problema:** getCurrentUserId() retorna null e getCurrentUserName() retorna "SYSTEM" quando não há CustomUserDetails no SecurityContext — o listener claramente prevê eventos de origem não autenticada/sistema. Porém AuditLog.userId é @Column(nullable = false) (AuditLog.java:46-47) e a migration V28__create_audit_logs_table.sql:10 define user_id UUID NOT NULL REFERENCES users(id). O caminho de fallback é impossível de persistir: qualquer tentativa gera DataIntegrityViolationException. Como o AuditLogListener é @EventListener síncrono e AuditLogService.log é @Transactional com propagação REQUIRED (junta-se à transação do publicador), a falha do insert de auditoria reverte a própria transição de status de negócio, devolvendo um 409 opaco ao cliente. O fallback "SYSTEM" para userName sem fallback equivalente para userId é assimétrico e hoje é código morto que só existe para falhar.
- **Cenário de falha:** Qualquer evento *StatusChangedEvent publicado sem principal autenticado — ex.: um futuro job @Scheduled que expira cotações em 7 dias, ou o fluxo WhatsApp (WhatsAppFlowCompletionService:78 já chama quotationService.create sem autenticação; se um dia disparar updateStatus/auto-conversão) — faz o insert em audit_logs violar NOT NULL de user_id, lança DataIntegrityViolationException dentro da transação do service e reverte a mudança de status inteira. O negócio quebra silenciosamente com 409 em vez de apenas perder o log.
- **Correção:** Decidir o contrato: (a) tornar user_id nullable (nova migration V38 com ALTER TABLE audit_logs ALTER COLUMN user_id DROP NOT NULL, removendo ou mantendo a FK) para suportar ações de sistema, mantendo user_name = "SYSTEM"; ou (b) se auditoria só vale para ações humanas, remover o fallback e falhar cedo com mensagem clara. Em ambos os casos, considerar isolar o log de auditoria de falhas que revertam o negócio apenas se isso for desejado — hoje a atomicidade é convenção do projeto, então o ponto principal é o (a)/(b).

#### ✅ RESOLVIDO · P2 · PLATFORM_ADMIN não consegue consultar audit logs: @PreAuthorize bloqueia antes do validateAccess que o autoriza

`audit/api/AuditLogController.java:31` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `cb5fa95`** (PR #3, 2026-07-09) — o bean `RoleHierarchy` faz `ROLE_PLATFORM_ADMIN` satisfazer `hasAnyRole('OWNER','ADMIN')`; o `validateAccess` já trata o cross-tenant. **Verificado em runtime:** `GET /api/v1/tenants/{id}/audit-logs` com JWT de PLATFORM_ADMIN retornou HTTP 200.

- **Problema:** O endpoint GET /api/v1/tenants/{tenantId}/audit-logs usa @PreAuthorize("hasAnyRole('OWNER', 'ADMIN')"), mas CustomUserDetails.getAuthorities() retorna exclusivamente ROLE_PLATFORM_ADMIN quando platformAdmin=true (CustomUserDetails.java:29). O invariante do projeto diz que PLATFORM_ADMIN cruza tenants, e TenantAccessValidator.validateAccess implementa exatamente isso — mas o @PreAuthorize responde 403 antes de o método executar, tornando o caminho cross-tenant do validator inalcançável neste controller. Falha fechada (sem vazamento), porém auditoria é justamente o recurso que o suporte da plataforma precisaria consultar em qualquer tenant. Apenas 1 dos @PreAuthorize do codebase inclui PLATFORM_ADMIN, então o desvio é sistêmico, mas neste endpoint o impacto funcional é direto.
- **Cenário de falha:** Usuário com User.platformAdmin=true (JWT com platform_admin) chama GET /api/v1/tenants/{qualquer-tenant}/audit-logs para investigar um incidente → recebe 403 AccessDeniedException do @PreAuthorize, mesmo sendo o papel desenhado para cruzar tenants; o ramo isPlatformAdmin() do TenantAccessValidator nunca executa.
- **Correção:** Incluir PLATFORM_ADMIN no @PreAuthorize deste endpoint: hasAnyRole('OWNER', 'ADMIN', 'PLATFORM_ADMIN') — o validateAccess já trata corretamente o cross-tenant. Se a exclusão for intencional, documentar o invariante real (PLATFORM_ADMIN só acessa endpoints explicitamente liberados) no CLAUDE.md para alinhar convenção e código.

### `auth`

#### ✅ RESOLVIDO · P2 · Sem detecção de reuso de refresh token revogado — replay pós-rotação não revoga a família de tokens

`auth/application/service/AuthService.java:115` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/refresh-token-reuse-detection`** (PR #25, 2026-07-10) — no branch `isRevoked()`, apresentar um refresh token já rotacionado passa a ser tratado como comprometimento (BCP OAuth 2.1): `refreshTokenRepository.revokeAllByUserId(userId)` revoga toda a família da sessão e loga o evento (`log.warn`), antes de lançar. O branch da corrida (`revokeIfActive == 0`) permanece só rejeitando — é double-submit legítimo, não reuso. Teste `AuthServiceRefreshReuseTest` (reuso revoga a família; corrida não).

- **Problema:** Quando um token já revogado é apresentado (linha 115), o service apenas lança IllegalArgumentException (400). A apresentação de um token rotacionado é o sinal clássico de roubo (o legítimo já o trocou); a prática padrão de rotação (RFC 6749 BCP / OAuth 2.1) é tratar reuso como comprometimento e revogar todos os tokens do usuário (revokeAllByUserId já existe no repositório e não é usado aqui). Hoje o atacante que perdeu a corrida pode continuar tentando sem nenhuma consequência para a sessão roubada.
- **Cenário de falha:** Token roubado é usado pelo atacante depois que o cliente legítimo já renovou: API responde 400 e a cadeia ativa do atacante (se ele renovou primeiro — ver finding da race) ou do usuário segue intocada; nenhum alerta, nenhuma revogação em cascata.
- **Correção:** No branch isRevoked(), chamar refreshTokenRepository.revokeAllByUserId(storedToken.getUserId()) antes de lançar a exceção, e logar o evento (candidato a AuditLog).

#### ✅ RESOLVIDO · P2 · Login revela status da conta antes de verificar a senha (enumeração de contas)

> ✅ **Resolvido em `fix/auth-hardening-batch-p2`** (PR #39, 2026-07-10) — a senha é verificada PRIMEIRO, sempre rodando bcrypt (contra um hash decoy computado no `@PostConstruct` quando o e-mail não existe), com a mesma mensagem genérica para e-mail inexistente e senha errada. O status "desativado" só é revelado após a senha correta — sem oráculo de mensagem nem de timing.

`auth/application/service/AuthService.java:48` · _Segurança/Multi-tenant_

- **Problema:** Em login(), a checagem !user.isActive() (linhas 48-50) roda ANTES de passwordEncoder.matches (linha 52) e retorna a mensagem distinta 'Conta de usuário desativada'. Um atacante sem credenciais válidas distingue três estados: e-mail inexistente ('Email ou senha inválidos', resposta rápida — sem custo bcrypt), conta desativada ('Conta de usuário desativada') e conta ativa com senha errada ('Email ou senha inválidos', resposta lenta). Além do vazamento pela mensagem, o findByEmail que falha sem executar bcrypt cria um oráculo de timing para enumerar e-mails cadastrados.
- **Cenário de falha:** POST /auth/login com {email: alvo@x.com, password: 'qualquer'} → resposta 'Conta de usuário desativada' confirma que o e-mail existe na base sem conhecer a senha; medição de latência distingue e-mails existentes dos inexistentes.
- **Correção:** Verificar a senha primeiro (ou sempre executar um matches contra um hash dummy quando o e-mail não existe) e só então checar isActive, retornando a mesma mensagem genérica em todos os casos de falha.

#### ✅ RESOLVIDO · P2 · Logout revoga todas as sessões do usuário em todos os tenants e dispositivos

> ✅ **Resolvido em `fix/auth-hardening-batch-p2`** (PR #39, 2026-07-10) — `logout(userId, tenantId)` revoga só os tokens do tenant da sessão via novo `revokeAllByUserIdAndTenantId` (null-safe p/ PLATFORM_ADMIN); `AuthController` passa o `tenantId` do `CustomUserDetails`. Sessões em outros tenants/dispositivos são preservadas.

`auth/application/service/AuthService.java:137` · _Bug/Correção_

- **Problema:** logout(userId) chama revokeAllByUserId, que revoga TODOS os refresh tokens do usuário, ignorando o tenant da sessão corrente (o tenantId está disponível no CustomUserDetails/TenantContextHolder e é persistido em cada RefreshToken, mas não é usado). O modelo suporta usuário multi-tenant (UserTenantRole N:N) e multi-dispositivo; sair de um painel derruba a renovação de todas as outras sessões. O RefreshTokenRepository nem possui um revoke escopado por tenant/token.
- **Cenário de falha:** Usuário pertence aos tenants A e B e está logado nos dois (abas/dispositivos distintos). Faz logout do painel do tenant A → o refresh token da sessão do tenant B também é revogado; na próxima renovação a sessão B cai com 'Token de atualização inválido'.
- **Correção:** Receber o refresh token (ou o tenantId da sessão) no logout e revogar apenas a cadeia correspondente — ex.: revokeAllByUserIdAndTenantId(userId, tenantId) — mantendo um endpoint separado de 'logout de todos os dispositivos' se o comportamento global for desejado.

#### ✅ RESOLVIDO · P2 · Tabela refresh_tokens cresce sem limite — nenhuma limpeza de tokens expirados/revogados

> ✅ **Resolvido em `fix/auth-hardening-batch-p2`** (PR #39, 2026-07-10) — `RefreshTokenRepository.deleteAllByExpiresAtBefore` + job diário `RefreshTokenCleanupJob` (`@Scheduled`, cron configurável) removem tokens expirados; `@EnableScheduling` adicionado ao app (os `@Scheduled` estavam dormentes, incluindo a expiração de sessões WhatsApp). Migration **V42** dropa o índice `idx_rt_token_hash` duplicado. (Revogados dentro do TTL ficam para a detecção de reuso e caem ao expirar.)

`auth/domain/repository/RefreshTokenRepository.java:10` · _Bug/Correção_

- **Problema:** Cada login e cada refresh inserem uma linha nova em refresh_tokens (saveRefreshToken), e linhas revogadas/expiradas nunca são apagadas — o repositório não tem delete e não existe job agendado (@Scheduled) no projeto para purge. Com rotação a cada refresh, um único usuário ativo gera dezenas de linhas por dia; a tabela cresce monotonicamente, degradando o findByTokenHash e inflando o banco. Detalhe menor no schema: V6 cria idx_rt_token_hash redundante com o índice único implícito da constraint UNIQUE em token_hash.
- **Cenário de falha:** Operação com ~1000 usuários ativos e access token curto: milhões de linhas mortas em poucos meses; vacuum e índices cada vez maiores, sem nenhum mecanismo para conter o crescimento.
- **Correção:** Adicionar um deleteAllByExpiresAtBefore(OffsetDateTime) e um job @Scheduled diário para remover tokens expirados/revogados; remover o índice idx_rt_token_hash duplicado numa próxima migration.

#### ✅ RESOLVIDO · P2 · JWT parseado duas vezes por requisição no filtro de autenticação

> ✅ **Resolvido em `fix/auth-hardening-batch-p2`** (PR #39, 2026-07-10) — o filtro parseia o JWT **uma vez** dentro de `try/catch (JwtException | IllegalArgumentException)`, reusando as `Claims`; `isTokenValid` removido do fluxo (e do `JwtTokenProvider`, pois era o único uso). Metade da verificação HMAC/parse no hot path.

`auth/infrastructure/JwtAuthenticationFilter.java:36` · _Qualidade/Arquitetura_

- **Problema:** doFilterInternal chama jwtTokenProvider.isTokenValid(token) (que internamente executa parseAccessToken com verificação de assinatura) e, em seguida, parseAccessToken(token) de novo na linha 37 — a assinatura HMAC e o parsing do JWT são computados duas vezes em toda requisição autenticada. Além do custo, o padrão try-boolean esconde o motivo real da rejeição (expirado vs assinatura inválida), que poderia alimentar logs/telemetria.
- **Cenário de falha:** Toda requisição autenticada paga o dobro do custo de verificação HMAC + parse; sob carga é trabalho desperdiçado mensurável no hot path do filtro.
- **Correção:** Parsear uma única vez dentro de try/catch (JwtException | IllegalArgumentException) e usar as Claims resultantes; remover isTokenValid do fluxo do filtro.

#### ✅ RESOLVIDO · P2 · Falha de autenticação no login/refresh retorna 400 em vez de 401

`auth/application/service/AuthService.java:46` · _Qualidade/Arquitetura_

> ✅ **Resolvido em `fix/decision-cors-tenant-create-401`** (PR #26, 2026-07-10) — nova `InvalidCredentialsException` (→ **401** no `GlobalExceptionHandler`) lançada nas falhas de autenticação: login com e-mail inexistente/senha errada e refresh com token inválido/expirado/revogado. Regras de negócio (conta desativada, tenant) seguem `IllegalArgumentException`→400. Mensagem de login continua genérica (anti-enumeração). e2e `01-auth-security` atualizado p/ 401. Testes `AuthServiceLoginFailureTest`/`AuthServiceRefreshReuseTest`.

- **Problema:** Credenciais inválidas, token de refresh inválido/expirado/revogado — todos lançam IllegalArgumentException, que o GlobalExceptionHandler mapeia para 400 Bad Request. Embora IllegalArgumentException→400 seja o padrão do projeto para regra de negócio, falha de autenticação é semanticamente 401 Unauthorized (o próprio SecurityConfig já responde 401 no authenticationEntryPoint para token ausente/inválido em rotas protegidas). O cliente não consegue distinguir 'payload malformado' de 'sessão expirada — refaça login', o que complica a lógica de renovação automática no frontend.
- **Cenário de falha:** SPA intercepta respostas 401 para redirecionar ao login; quando o refresh token expira, a API devolve 400, o interceptor não dispara e o usuário fica preso em requisições falhando até recarregar manualmente.
- **Correção:** Introduzir uma AuthenticationFailedException dedicada mapeada para 401 no GlobalExceptionHandler (ou usar BadCredentialsException do Spring Security com handler próprio) para login e refresh.

### `blacklist`

#### ✅ RESOLVIDO · P2 · Default de reason só cobre null e model em branco cria entrada inerte

> ✅ **Resolvido em `fix/misc-avulsos-batch-p2`** (PR #44, 2026-07-10) — `BlacklistService.create` normaliza `model`/`reason` com `StringUtils.hasText` (blank→null): model vazio vira bloqueio brand-wide (não uma entrada inócua com "") e reason vazio cai no default.

`blacklist/application/service/BlacklistService.java:46` · _Bug/Correção_

- **Problema:** Em create, o fallback do reason ('Nao trabalhamos com este veiculo') só é aplicado quando request.reason() == null; uma string em branco passa pelo @Size(max=255) do DTO (não há @NotBlank/normalização), é trimada para "" e gravada vazia. Pior: model em branco (ex. "  ") vira "" — valor não-nulo — e a entrada resultante nunca casa em findMatchingEntries (upper(b.model) = upper(:model) exige igualdade exata com "") nem funciona como bloqueio brand-wide (que exige b.model IS NULL). O admin acredita ter bloqueado a marca inteira, mas a entrada é inócua.
- **Cenário de falha:** Admin cria entrada com brand='FIAT' e model='  ' (espaço vindo de um form). A entrada é salva com model="". Uma cotação de qualquer FIAT chama isBlacklisted(unitId, 'FIAT', 'UNO MILLE 1.0'): a cláusula (b.model IS NULL OR upper(b.model) = upper(:model)) é falsa para model="" → veículo não é bloqueado, silenciosamente.
- **Correção:** Normalizar blank→null antes de persistir (ex. StringUtils.hasText) para model e reason, de modo que model vazio vire bloqueio brand-wide e reason vazio caia no default. O default de reason já existe em 3 lugares (service linha 47, @Builder.Default na entidade linha 33 e DEFAULT na migration V20) — vale centralizar em um só.

#### ✅ RESOLVIDO · P2 · Listagem sem paginação e isBlacklisted materializa entidades para um teste de existência

> ✅ **Resolvido em `fix/misc-avulsos-batch-p2`** (PR #44, 2026-07-10) — GET da blacklist retorna `Page` com `@PageableDefault(sort="createdAt", DESC)`; `isBlacklisted` usa `existsMatchingEntry` (`SELECT COUNT(b) > 0`) em vez de hidratar entidades só p/ `isEmpty()` — relevante no caminho quente do lookup de placa.

`blacklist/api/BlacklistController.java:31` · _Qualidade/Arquitetura_

- **Problema:** O GET retorna List<BlacklistEntryResponse> completo, desviando do padrão do projeto de Pageable + @PageableDefault(sort = "createdAt", direction = DESC) usado nos demais módulos de listagem. Além disso, BlacklistService.isBlacklisted (linha 62-64) executa findMatchingEntries e carrega as entidades inteiras só para chamar .isEmpty() — um exists (SELECT COUNT/CASE ou finder existsBy) evitaria a hidratação, relevante porque esse método está no caminho quente de toda consulta de placa (VehicleLookupService:87).
- **Cenário de falha:** Tenant com blacklist grande (centenas/milhares de entradas por unit, ex. importação de lista de restrição): o GET devolve tudo em uma resposta sem paginação, e cada lookup de placa hidrata entidades desnecessariamente. Sem quebra funcional, mas degradação de latência/memória e inconsistência com o restante da API.
- **Correção:** Trocar o retorno para Page<BlacklistEntryResponse> com Pageable + @PageableDefault, e substituir findMatchingEntries(...).isEmpty() por uma @Query 'SELECT COUNT(b) > 0 ...' ou método exists equivalente.

### `config`

#### ✅ RESOLVIDO · P2 · CORS: allowedOriginPatterns("*") combinado com allowCredentials(true) reflete qualquer Origin com credenciais permitidas

`config/CorsConfig.java:14` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/decision-cors-tenant-create-401`** (PR #26, 2026-07-10) — origins agora configuráveis por ambiente via `app.cors.allowed-origins` (`@Value`, lista separada por vírgula; default de dev `localhost:5173/3000`). Deixa de ser `*` com credenciais. `allowedOriginPatterns` mantém compat com o whitelabel (aceita padrões como `https://*.starnext.com.br`) e com `allowCredentials(true)`. Documentado em `.env.example` (`APP_CORS_ALLOWED_ORIGINS`).

- **Problema:** `allowedOriginPatterns("*")` + `.allowCredentials(true)` (CorsConfig.java:14,17) faz o Spring refletir qualquer `Origin` de volta em `Access-Control-Allow-Origin` com `Access-Control-Allow-Credentials: true` — a combinação que a proteção do navegador tenta impedir. Hoje o dano é contido porque a autenticação é 100% Bearer header (nenhum cookie/sessão: auth stateless, refresh token no body), então um site malicioso não consegue anexar credenciais automaticamente. Mas `allowCredentials(true)` é inútil nesse modelo e vira uma bomba armada: se qualquer autenticação por cookie for introduzida (ex. refresh token em cookie httpOnly, prática comum), todo site da internet passa a poder fazer requests autenticadas cross-origin e ler as respostas. Detalhe adicional: o header `X-Tenant-ID` é permitido (linha 16) mas nenhum código do backend o lê — código morto que sugere seleção de tenant por header, contrariando o invariante 'o JWT contém a verdade'.
- **Cenário de falha:** Futuro PR move o refresh token para cookie httpOnly (hardening comum) sem tocar no CORS → qualquer página maliciosa faz `fetch('https://api.../api/v1/auth/refresh', {credentials:'include'})`, obtém access token novo e lê a resposta, sequestrando a sessão de qualquer usuário logado de qualquer tenant.
- **Correção:** Como o design é whitelabel com domínios por tenant, manter `allowedOriginPatterns("*")` mas trocar para `.allowCredentials(false)` (Bearer auth não precisa de credenciais CORS). Remover `X-Tenant-ID` da lista de headers permitidos. Opcionalmente, evoluir para um `CorsConfigurationSource` dinâmico que valide o Origin contra os customDomains cadastrados.

#### ✅ RESOLVIDO · P2 · permitAll em /api/v1/tenants/*/files/* sem restrição de método HTTP também libera o DELETE na filter chain

> ✅ **Resolvido em `fix/security-hardening-batch-p2`** (PR #43, 2026-07-10) — o matcher virou `requestMatchers(HttpMethod.GET, "/api/v1/tenants/*/files/*").permitAll()`: só o GET de download é público; DELETE/PUT nesse path voltam a exigir autenticação na filter chain (duas camadas, não só o `@PreAuthorize`).

`config/SecurityConfig.java:40` · _Segurança/Multi-tenant_

- **Problema:** O requestMatcher `"/api/v1/tenants/*/files/*"` (SecurityConfig.java:40) casa com qualquer método HTTP, mas o único endpoint que deve ser público é o `GET` de download (FileController.download). O `DELETE /api/v1/tenants/{tid}/files/{fid}` casa com o mesmo pattern e passa pela filter chain como permitAll — hoje ele só não é anonimamente executável porque `FileController.delete` tem `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")` (FileController.java:56), que nega ROLE_ANONYMOUS com 403. Ou seja, a proteção do delete depende de uma única camada (method security) em vez das duas camadas que o resto da API tem; remover ou esquecer o @PreAuthorize num refactor tornaria a exclusão de arquivos pública. O POST de upload não é afetado (path `/files` sem segmento final não casa com `/files/*`).
- **Cenário de falha:** Refactor futuro extrai o delete para outro controller/método e omite o @PreAuthorize (os outros handlers confiam na filter chain para exigir autenticação) → `DELETE /api/v1/tenants/{tid}/files/{fid}` anônimo passa a apagar arquivos de qualquer tenant com UUIDs conhecidos (que são públicos, pois aparecem nas URLs de download).
- **Correção:** Restringir o matcher por método: `.requestMatchers(HttpMethod.GET, "/api/v1/tenants/*/files/*").permitAll()`.

#### ✅ RESOLVIDO · P2 · Handlers 401/403 do SecurityConfig duplicam o contrato de erro à mão em vez de usar ErrorResponse.of

> ✅ **Resolvido em `fix/security-hardening-batch-p2`** (PR #43, 2026-07-10) — os handlers `authenticationEntryPoint`/`accessDeniedHandler` serializam `ErrorResponse.of(401/403, ...)` via o `objectMapper` injetado, em vez de `Map.of` à mão — um único contrato de erro (sem drift se `ErrorResponse` ganhar campo, e timestamp via JavaTimeModule).

`config/SecurityConfig.java:55` · _Qualidade/Arquitetura_

- **Problema:** O `authenticationEntryPoint` e o `accessDeniedHandler` (SecurityConfig.java:52-71) montam o JSON de erro com `Map.of("status",...,"error",...,"message",...,"timestamp", OffsetDateTime.now().toString())`, duplicando manualmente o contrato de `shared/dto/ErrorResponse` que o GlobalExceptionHandler usa em todos os outros erros. Além da duplicação (drift silencioso se ErrorResponse ganhar um campo, ex. `path` ou `traceId`), o timestamp é serializado via `toString()` em vez do ObjectMapper/JavaTimeModule, e `Map.of` não garante ordem de chaves. O próprio `objectMapper` já está injetado — bastaria serializar `ErrorResponse.of(401, "Unauthorized", "Authentication required")`.
- **Cenário de falha:** ErrorResponse ganha um campo novo (ex. `path`) consumido pelo frontend para exibir erros → todas as respostas de erro da API o incluem, exceto 401/403 vindos da filter chain → parser do front quebra ou trata esses erros de forma inconsistente, e o bug só aparece em produção quando um token expira.
- **Correção:** Substituir os Map.of por `objectMapper.writeValueAsString(ErrorResponse.of(401, "Unauthorized", "Authentication required"))` (idem para 403), mantendo um único contrato de erro.

### `contract`

#### ✅ RESOLVIDO · P2 · Race condition na geração do contract_number — MAX+1 sem lock causa 409 espúrio na conversão de cotações concorrentes

`contract/application/service/ContractService.java:140` · _Bug/Correção_

> ✅ **Resolvido em `fix/atomic-number-sequence`** (PR #11, Fix #4 Parte B, 2026-07-09) — `MAX+1` trocado por contador atômico `number_sequence(tenant, scope, year, counter)` via `INSERT ... ON CONFLICT DO UPDATE SET counter = counter + 1 RETURNING counter` (`NumberSequenceRepository.nextValue`, lock de linha do Postgres). Migration V39 com seed do MAX atual p/ não colidir. Teste `NumberSequenceRepositoryTest`.

- **Problema:** generateContractNumber faz read-then-increment: findMaxSequenceForTenantAndYear (SELECT MAX ... em ContractRepository.java:31-33) e depois +1, sem lock pessimista, sequence de banco ou retry. Duas conversões de cotação simultâneas no mesmo tenant leem o mesmo MAX e geram o mesmo número (ex.: 2026-0042). A constraint uq_contract_number_tenant (V25__create_contracts_table.sql:19) impede duplicata, mas a transação perdedora estoura DataIntegrityViolationException no commit → HTTP 409 "Registro já existe ou restrição violada", revertendo também a transição APPROVED→CONVERTED da cotação (mesma transação de QuotationService.updateStatus) — depois de o QuotationStatusChangedEvent já ter disparado notificação assíncrona ao cliente.
- **Cenário de falha:** Dois vendedores/admins convertem cotações diferentes do mesmo tenant no mesmo instante: ambos leem MAX=41, ambos tentam gravar 2026-0042; o segundo commit falha com 409 sem relação com dado duplicado do usuário, a cotação dele volta a APPROVED, mas o associado já recebeu e-mail/WhatsApp de "cotação convertida".
- **Correção:** Usar uma sequence do Postgres por tenant/ano (tabela de contadores com SELECT ... FOR UPDATE) ou retry em cima da DataIntegrityViolationException dentro de nova transação. Alternativa simples: @Lock(PESSIMISTIC_WRITE) na query de MAX ou advisory lock por tenantId.

#### ✅ RESOLVIDO · P2 · Filtro customerId silenciosamente ignorado quando status também é informado (else-if em vez de and)

`contract/application/service/ContractService.java:68` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — `else if` trocado por dois `if` independentes; `status` e `customerId` passam a compor juntos na Specification.

- **Problema:** Em list(), os filtros são mutuamente exclusivos: `if (status != null) {...} else if (customerId != null) {...}`. Se o cliente da API passa os dois query params, o customerId é descartado sem erro nem aviso. Não há razão de negócio para a exclusividade — são Specifications componíveis e deveriam ser combinadas com .and() (o próprio repositório tem finders separados por status e por customer, evidenciando que os dois eixos de filtro são esperados).
- **Cenário de falha:** GET /contracts?status=ACTIVE&customerId=<uuid-do-associado-X> retorna TODOS os contratos ativos da unidade, não só os do associado X. Um frontend que monta a tela "contratos ativos do associado" exibe contratos de outros clientes; um consumidor SELLER não vaza dados (ownedBySeller ainda aplica), mas MANAGER/ADMIN recebem resultado errado e podem agir sobre o contrato do associado errado.
- **Correção:** Trocar o else-if por dois ifs independentes: `if (status != null) spec = spec.and(withStatus(status)); if (customerId != null) spec = spec.and(withCustomerId(customerId));`.

#### ✅ RESOLVIDO · P2 · IllegalStateException em createFromQuotation vira 500 genérico — fora do padrão do GlobalExceptionHandler

`contract/application/service/ContractService.java:38` · _Bug/Correção_

> ✅ **Resolvido em `fix/global-exception-handler`** (PR #9, Fix #5, 2026-07-09) — `IllegalStateException` agora é mapeada para 409 (log WARN) no `GlobalExceptionHandler`, em vez de cair no catch-all 500.

- **Problema:** O guard `existsByQuotationId` lança IllegalStateException("Contract already exists for this quotation"), mas o GlobalExceptionHandler não tem handler para IllegalStateException — cai no handler genérico Exception→500 "An unexpected error occurred" (GlobalExceptionHandler.java:69-74), com log de ERROR e possivelmente alerta no Sentry. O padrão do projeto para regra de negócio violada é IllegalArgumentException→400 (ou deixar a constraint uq_contract_quotation gerar DataIntegrityViolationException→409).
- **Cenário de falha:** Estado residual (ex.: contrato criado mas cotação revertida por falha parcial anterior, ou dupla submissão em janela de corrida onde a primeira já commitou) faz o cliente receber 500 Internal Server Error em vez de um 4xx explicável, e o incidente aparece como erro de servidor no monitoramento.
- **Correção:** Trocar por IllegalArgumentException (→400) ou lançar exceção própria mapeada para 409, alinhando com o mapeamento documentado do GlobalExceptionHandler.

#### ✅ RESOLVIDO · P2 · Evento publicado antes do commit — notificação @Async pode ser enviada para transação que sofre rollback

`contract/application/service/ContractService.java:120` · _Bug/Correção_

> ✅ **Resolvido em `fix/notification-after-commit`** (PR #7, 2026-07-09) — os listeners de notificação (Contract/Sinistro) passaram a `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`, então e-mail/WhatsApp só disparam **após o commit** da transação de mudança de status. O `AuditLogListener` permanece `@EventListener` síncrono (grava na mesma transação). Teste `NotificationListenerWiringTest`.

- **Problema:** updateStatus publica ContractStatusChangedEvent dentro do método @Transactional, e o ContractNotificationListener é @Async("notificationExecutor") + @EventListener simples (ContractNotificationListener.java:18-19) — dispara no publish, não após o commit. Qualquer falha entre o publishEvent e o commit (flush tardio, violação de constraint, queda de conexão) reverte a mudança de status no banco, mas o e-mail/WhatsApp de "contrato suspenso/cancelado" já foi enviado ao associado. A auditoria síncrona não sofre disso (roda na mesma transação e reverte junto).
- **Cenário de falha:** Admin cancela um contrato; o commit falha (ex.: timeout de conexão no flush). O contrato permanece ACTIVE no banco, mas o associado recebe e-mail informando que seu contrato foi CANCELLED — dano reputacional e ticket de suporte.
- **Correção:** No listener de notificação, usar @TransactionalEventListener(phase = AFTER_COMMIT) combinado com @Async, mantendo @EventListener síncrono apenas para o AuditLogListener. Vale aplicar ao padrão equivalente de quotation e sinistro.

#### ✅ RESOLVIDO · P2 · Finders paginados mortos no ContractRepository (substituídos por Specifications)

> ✅ **Resolvido em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — removidos `findAllByUnitId`/`findAllByUnitIdAndStatus`/`findAllByUnitIdAndCustomerId` e os imports `Page`/`Pageable` órfãos; mantidos `findByIdAndUnitId`, `existsByQuotationId` e os counts.

`contract/domain/repository/ContractRepository.java:17` · _Qualidade/Arquitetura_

- **Problema:** findAllByUnitId, findAllByUnitIdAndStatus e findAllByUnitIdAndCustomerId (linhas 17-21) não têm nenhum uso no código — ContractService.list migrou para JpaSpecificationExecutor + DataScopeSpecs e os únicos consumidores externos usam os counts (DashboardService) e findByIdAndUnitId/existsByQuotationId. Código morto convida a reuso futuro sem o escopo ownedBySeller do SELLER, contornando o invariante de dados.
- **Cenário de falha:** Um desenvolvedor adiciona um endpoint novo e usa findAllByUnitIdAndStatus por parecer o caminho pronto — a listagem sai sem a restrição ownedBySeller para role SELLER, vazando contratos de outros vendedores da mesma unidade.
- **Correção:** Remover os três finders paginados não usados, mantendo apenas findByIdAndUnitId, existsByQuotationId, os counts e a query de MAX.

### `customer`

#### ✅ RESOLVIDO · P2 · CepLookupService sem timeout e sem tradução de erro externo: ViaCep fora do ar vira 500 e pode esgotar threads

`customer/infrastructure/CepLookupService.java:34` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-hardening-batch`** (PR #20, 2026-07-10) — o `RestClient` do ViaCep ganhou `SimpleClientHttpRequestFactory` com connect 3s / read 5s, e a chamada `retrieve().body()` passou a capturar `RestClientException` → `throw new ExternalApiException(...)` (502 pelo `GlobalExceptionHandler`, como no módulo `vehicle`).

- **Problema:** O RestClient é construído (linhas 18-26) sem connect/read timeout — o default do requestFactory pode bloquear indefinidamente — e a chamada retrieve().body() não captura RestClientException. O padrão do projeto é envolver falha de API externa em ExternalApiException → 502 (GlobalExceptionHandler.java:41-45, como faz o módulo vehicle); aqui um 5xx/timeout do ViaCep cai no handler genérico → 500 'Internal Server Error', mascarando que o problema é upstream.
- **Cenário de falha:** ViaCep indisponível ou lento: cada GET /api/v1/cep/{cep} segura um thread do servlet container indefinidamente (risco de esgotar o pool sob uso normal do formulário de endereço) e, quando o ViaCep responde 500, o cliente recebe 500 em vez de 502.
- **Correção:** Configurar ClientHttpRequestFactorySettings com connectTimeout/readTimeout (ex.: 3s/5s) e envolver a chamada em try/catch RestClientException → throw new ExternalApiException("Falha ao consultar CEP").

#### ✅ RESOLVIDO · P2 · SELLER tem visibilidade e escrita irrestritas sobre todos os clientes da unidade, sem DataScopeSpecs/ownedBySeller

> ✅ **Resolvido em `fix/rbac-scope-batch-p2`** (PR #38, 2026-07-10) — **decisão de produto do usuário: base de clientes compartilhada por unidade** (modelo associativista), não carteira individual. SELLER **removido da edição** (`PUT /customers/{id}` e `PUT .../addresses/{id}` → só OWNER/ADMIN), fechando a alteração de cadastro de clientes de colegas; continua podendo ver/criar. Documentado no `CustomerController`. Leitura em massa fica coberta pela auditoria. (Escopo por `Quotation.seller` foi recusado — recurso de produto maior, fica p/ o futuro.)

`customer/api/CustomerController.java:42` · _Segurança/Multi-tenant_

- **Problema:** O invariante do projeto diz que listagens usam DataScopeSpecs e que a role SELLER é restrita aos próprios registros (ownedBySeller). O módulo customer usa finders derivados (findAllByUnitId/searchByUnitId) sem Specification e permite a SELLER listar (linha 42), buscar, atualizar (linha 65) e sobrescrever via upsert (POST) QUALQUER cliente da unidade — incluindo carteira de outros vendedores, com exportação fácil da base (nome/telefone/CPF via search paginado). Customer não tem vínculo com Seller na entidade, então ownedBySeller não é estruturalmente aplicável hoje — mas a relação existe via Quotation.seller, e o desvio do padrão merece decisão explícita.
- **Cenário de falha:** Vendedor mal-intencionado com role SELLER pagina GET /customers?size=200 da unidade e copia toda a carteira de associados (dados pessoais) de colegas antes de sair da empresa; também pode editar telefone/e-mail de clientes de outros vendedores via PUT.
- **Correção:** Decidir e implementar o escopo: ou restringir SELLER aos clientes com cotação/contrato próprio (Specification juntando Quotation.seller, no padrão ownedBySeller dos outros módulos), ou documentar formalmente que a base de clientes é compartilhada por unidade e remover SELLER do PUT.

#### ✅ RESOLVIDO · P2 · GET /customers sem @PageableDefault: paginação sem ordenação estável pode repetir/pular registros entre páginas

`customer/api/CustomerController.java:48` · _Qualidade/Arquitetura_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — `@PageableDefault(sort = "createdAt", direction = DESC)` no handler.

- **Problema:** O padrão do projeto é Pageable + @PageableDefault(sort = "createdAt", direction = DESC) — seguido em CustomerInteractionController.java:54 mas não no list de clientes, que recebe Pageable cru. Sem ORDER BY, o Postgres não garante ordem estável entre execuções, e páginas consecutivas podem repetir ou omitir clientes.
- **Cenário de falha:** Frontend pagina GET /customers?page=0&size=20 e depois page=1 sem sort explícito; entre as duas queries o plano/ordem física muda e um cliente aparece nas duas páginas enquanto outro some — bug intermitente de UI difícil de reproduzir.
- **Correção:** Adicionar @PageableDefault(sort = "createdAt", direction = Sort.Direction.DESC) no parâmetro Pageable, como nos demais controllers.

#### ✅ RESOLVIDO · P2 · CepController sem @PreAuthorize, fora do padrão de autorização por endpoint

`customer/api/CepController.java:22` · _Qualidade/Arquitetura_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — `@PreAuthorize("hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')")` no endpoint de lookup de CEP.

- **Problema:** Todos os endpoints do projeto declaram @PreAuthorize("hasAnyRole(...)"); GET /api/v1/cep/{cep} não tem nenhum. Como /api/v1/cep/** não está no permitAll do SecurityConfig, exige autenticação (risco baixo — dado público de CEP), mas é o único endpoint do módulo sem autorização explícita e sem rate limiting, funcionando como proxy aberto ao ViaCep para qualquer JWT válido.
- **Cenário de falha:** Qualquer usuário autenticado (de qualquer tenant/role) pode martelar o endpoint em loop, consumindo threads do backend (agravado pela ausência de timeout no CepLookupService) e a cota/reputação do serviço ViaCep em nome da plataforma.
- **Correção:** Adicionar @PreAuthorize("isAuthenticated()") ou hasAnyRole com as roles operacionais, e considerar cache (o CEP é estático) para reduzir chamadas externas.

### `dashboard`

#### ✅ RESOLVIDO · P2 · month/year inválidos geram 500 (DateTimeException não mapeada) em vez de 400

`dashboard/application/service/DashboardService.java:38` · _Bug/Correção_

> ✅ **Resolvido em `fix/global-exception-handler`** (PR #9, Fix #5, 2026-07-09) — handler de `DateTimeException` → 400 adicionado ao `GlobalExceptionHandler`.

- **Problema:** `YearMonth.of(year, month)` lança `java.time.DateTimeException` para month fora de 1-12 ou year fora do range. DateTimeException não estende IllegalArgumentException, então não cai no handler de 400 do GlobalExceptionHandler (linha 29) — cai no handler genérico `Exception` (linha 69), retornando 500 'Internal Server Error' e logando como erro não tratado (poluindo Sentry). O controller (linhas 30-38) não valida os params (sem @Min/@Max, sem @Validated na classe).
- **Cenário de falha:** GET /api/v1/tenants/{id}/dashboard?month=13&year=2026 → HTTP 500 + evento no Sentry, quando o contrato do projeto (IllegalArgumentException→400) exige 400 Bad Request para entrada inválida.
- **Correção:** Validar no controller com `@RequestParam @Min(1) @Max(12) Integer month` + `@Validated` na classe (e mapear ConstraintViolationException→400 no handler), ou envolver YearMonth.of em try/catch relançando IllegalArgumentException.

#### ✅ RESOLVIDO · P2 · Janela do período perde o último segundo do mês e usa fuso misto (UTC vs. default da JVM)

> ✅ **Resolvido em `fix/dashboard-perf-aggregation-p2`** (PR #35, 2026-07-10) — janela meio-aberta `[1º instante do mês, 1º instante do mês seguinte)` (`createdAt >= start AND < end`) montada no fuso de negócio (`app.business-zone`, default `America/Sao_Paulo`), no service e no default de mês/ano do controller.

`dashboard/application/service/DashboardService.java:39` · _Bug/Correção_

- **Problema:** Dois problemas de borda: (1) `periodEnd = atEndOfMonth().atTime(23, 59, 59)` trunca em segundos; `createdAt` (BaseEntity) tem precisão de microssegundos, então registros criados entre 23:59:59.000001 e 23:59:59.999999 do último dia ficam fora do `CreatedAtBetween` (between é inclusivo mas o teto está abaixo do fim real do mês). (2) O período é montado em `ZoneOffset.UTC` enquanto o default de mês/ano no controller usa `YearMonth.now()` no fuso da JVM (DashboardController.java:36) — no Brasil (UTC-3), entre 21:00 e 23:59 do último dia do mês local o servidor em UTC já resolve o mês seguinte, e os limites UTC deslocam 3h em relação ao mês de negócio percebido pelo usuário.
- **Cenário de falha:** Cotação convertida em 31/07 23:59:59.500 UTC não entra nas estatísticas de julho nem de agosto (some do dashboard). Operador consulta o dashboard às 21:30 locais do dia 31/07: o default vira agosto e/ou cotações criadas na noite do dia 31 local aparecem no mês 'errado'.
- **Correção:** Usar limites meio-abertos: `start = atDay(1).atStartOfDay().atOffset(UTC)` e `end = plusMonths(1)` idem, trocando o Between por `>= start AND < end` (GreaterThanEqual/LessThan). Definir explicitamente o fuso de negócio (ex.: America/Sao_Paulo) para montar os limites e para o YearMonth.now() do default.

#### ✅ RESOLVIDO · P2 · Tempestade de queries: contagens por status em loop + N+1 por vendedor

> ✅ **Resolvido em `fix/dashboard-perf-aggregation-p2`** (PR #35, 2026-07-10) — counts por status/vendedor trocados por agregações `GROUP BY` (`[status,count]` e `[sellerId,status,count]`) nos repos de Quotation/Sinistro; vendedores com `JOIN FETCH s.user` (mata o N+1 do nome); dupla contagem de CONVERTED removida. De `~(4+2S+N·(S+2))` para `~O(1)` queries. Service preenche zeros p/ status ausentes, preservando a forma da resposta.

`dashboard/application/service/DashboardService.java:128` · _Qualidade/Arquitetura_

- **Problema:** Cada requisição do dashboard dispara: 4 counts do overview + 1 count por QuotationStatus (L90-99) + 1 count por SinistroStatus (L112-123) + para CADA vendedor ativo: 1 count por QuotationStatus para 'assigned' (countSellerQuotationsInPeriodBy*, L177-191) + 1 count de CONVERTED (redundante — CONVERTED já foi contado no loop de 'assigned') + 1 SELECT lazy de `seller.getUser()` para o nome (L164, Seller.user é LAZY). Com S statuses e N vendedores: ~(4 + S + S + N*(S+2)) queries; para 30 vendedores, ~180+ round-trips ao Postgres por refresh de dashboard. Tudo isso é substituível por poucas agregações `GROUP BY status` / `GROUP BY seller_id, status` com JOIN FETCH do user.
- **Cenário de falha:** Tenant com 50 vendedores ativos e dashboard com auto-refresh no frontend: cada carga executa ~350 queries; sob concorrência esgota o pool de conexões e degrada a API inteira (endpoint autenticado, mas barato de martelar).
- **Correção:** Criar @Query de agregação nos repositórios (ex.: `SELECT q.status, COUNT(q) FROM Quotation q WHERE ... GROUP BY q.status` e `SELECT q.seller.id, q.status, COUNT(q) ... GROUP BY q.seller.id, q.status`) e carregar sellers com `JOIN FETCH s.user`. Também elimina a dupla contagem de CONVERTED.

#### ✅ RESOLVIDO · P2 · Dashboard filtrado por unidade lista vendedores de todas as unidades do tenant

> ✅ **Resolvido em `fix/dashboard-perf-aggregation-p2`** (PR #35, 2026-07-10) — `buildSellerPerformance` escopa os vendedores à unidade via `findAllWithUserByTenantIdAndUnitIdAndStatus` (SellerUnitAssignment) quando `unitId` informado.

`dashboard/application/service/DashboardService.java:131` · _Qualidade/Arquitetura_

- **Problema:** `buildSellerPerformance` sempre parte de `sellerRepository.findAllByTenantIdAndStatus(tenantId, ACTIVE)` — mesmo quando `unitId` foi informado. O modelo tem `SellerUnitAssignment` (Seller.unitAssignments) exatamente para vincular vendedor↔unidade, mas ele é ignorado: vendedores de outras unidades aparecem na resposta com assigned=0/converted=0, e as metas (goalsMap, L133) são buscadas tenant-wide. O resultado polui o payload e mistura escopo de unidade com escopo de tenant na mesma resposta.
- **Cenário de falha:** Operadora com 10 unidades e 80 vendedores: gestor filtra o dashboard pela unidade X (5 vendedores) e recebe 80 linhas de SellerPerformance, 75 delas zeradas e irrelevantes — além de expor nomes/metas de vendedores de outras unidades num contexto que deveria estar escopado à unidade (agrava o achado de escopo por role).
- **Correção:** Quando `unitId != null`, filtrar os sellers via SellerUnitAssignment (ex.: finder `findAllByTenantIdAndStatusAndUnitAssignments_Unit_Id(...)`) antes de montar as performances.

### `financial`

#### ✅ RESOLVIDO · P2 · updateStatus sem controle de concorrência — dupla transição concorrente gera eventos/auditoria duplicados e estado inconsistente

`financial/application/service/FinancialEntryService.java:128` · _Bug/Correção_

> ✅ **Resolvido em `fix/optimistic-locking`** (PR #10, Fix #4 Parte A, 2026-07-09) — `@Version` no `BaseEntity` faz a segunda transição concorrente falhar com `OptimisticLockingFailureException` → 409 (em vez de lost update). Combinado com o Fix #3 (notificação em AFTER_COMMIT + auditoria síncrona na mesma tx), a transição revertida não dispara evento/auditoria duplicados. Teste `OptimisticLockingTest`.

- **Problema:** BaseEntity não tem @Version e updateStatus não usa lock. Duas transações concorrentes leem o mesmo lançamento em PENDENTE, ambas passam em validateStatusTransition e ambas salvam e publicam FinancialEntryStatusChangedEvent. Como o save escreve todas as colunas, a última transação vence por inteiro.
- **Cenário de falha:** Requisição 1 marca PAGO (seta paidAt) e requisição 2 marca CANCELADO ao mesmo tempo: ambas leem status=PENDENTE, ambas validam, tx2 commita por último → lançamento final CANCELADO com paidAt nulo, mas a trilha de auditoria registra DUAS mudanças a partir de PENDENTE (PENDENTE→PAGO e PENDENTE→CANCELADO), e um evento de pagamento foi publicado para um lançamento que terminou cancelado. Mesmo problema com dois PAGO simultâneos: auditoria duplicada.
- **Correção:** Adicionar @Version ao BaseEntity (ou lock pessimista via findById com @Lock(PESSIMISTIC_WRITE) no updateStatus) para que a segunda transação falhe com OptimisticLockException/conflito em vez de sobrescrever silenciosamente.

#### ✅ RESOLVIDO · P2 · cancellationReason sem @Size(max=255) — payload longo vira 409 em vez de 400

`financial/application/dto/UpdateFinancialEntryStatusRequest.java:8` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — `@Size(max = 255)` no `cancellationReason` (casa com a coluna VARCHAR(255)) → 400 de validação em vez de 409 do banco.

- **Problema:** A coluna cancellation_reason é VARCHAR(255) (V37, linha 13) e o service só valida comprimento mínimo (>= 10 após trim, linha 118 do service). Não há @Size(max = 255) no DTO nem length check no service, então uma reason com mais de 255 caracteres passa toda a validação de negócio e estoura no flush do JPA. O service também persiste a string sem trim, apesar de validar o mínimo sobre o valor trimado.
- **Cenário de falha:** PUT .../status com {"status":"CANCELADO","cancellationReason":"<300 caracteres>"} → validação de mínimo passa, financialEntryRepository.save() lança DataIntegrityViolationException no commit → GlobalExceptionHandler devolve 409 Conflict (semântica errada; deveria ser 400 de validação de entrada), e o evento de status pode já ter sido publicado dentro da transação que vai abortar.
- **Correção:** Adicionar @Size(max = 255) (e opcionalmente @Size(min = 10) quando aplicável) no DTO, e persistir request.cancellationReason().trim() para coerência com a validação.

#### ✅ RESOLVIDO · P2 · Máquina de estados deixa VENCIDO como beco sem saída para cancelamento e permite VENCIDO antes do vencimento

> ✅ **Resolvido em `fix/misc-avulsos-batch-p2`** (PR #44, 2026-07-10) — `validateStatusTransition` passou a permitir **VENCIDO→CANCELADO** (com o `cancellationReason` já exigido); e marcar VENCIDO um lançamento com `dueDate` no futuro é rejeitado (400). Testes atualizados no `FinancialEntryServiceTest`.

`financial/application/service/FinancialEntryService.java:150` · _Bug/Correção_

- **Problema:** validateStatusTransition permite VENCIDO→PAGO mas proíbe VENCIDO→CANCELADO. Um lançamento que venceu nunca mais pode ser cancelado — cenário comum quando o contrato do associado é cancelado com mensalidades vencidas em aberto. Além disso, PENDENTE→VENCIDO é uma transição manual que não verifica dueDate (pode-se marcar como vencido um lançamento cujo vencimento é futuro) e não existe nenhum job que marque VENCIDO automaticamente, então o status VENCIDO depende inteiramente de ação manual.
- **Cenário de falha:** Contrato cancelado com mensalidade VENCIDO em aberto: PUT status=CANCELADO retorna 400 'Invalid status transition from VENCIDO to CANCELADO'; o lançamento fica eternamente como VENCIDO, inflando inadimplência/relatórios. Inverso: MANAGER marca VENCIDO um lançamento com dueDate daqui a 30 dias e o sistema aceita.
- **Correção:** Permitir VENCIDO→CANCELADO (exigindo cancellationReason como já se faz) e validar dueDate < now() na transição para VENCIDO — ou automatizar VENCIDO via job agendado e remover a transição manual.

#### ✅ RESOLVIDO · P2 · N+1 no mapeamento de listagem — Contract LAZY carregado linha a linha em toResponse

> ✅ **Resolvido em `fix/listing-n-plus-1-p2`** (PR #36, 2026-07-10) — `@EntityGraph(attributePaths="contract")` num override de `findAll(Specification, Pageable)` no `FinancialEntryRepository` carrega o contract junto na query da página (ToOne, sem paginação em memória).

`financial/application/service/FinancialEntryService.java:94` · _Qualidade/Arquitetura_

- **Problema:** list() faz findAll(spec, pageable) e mapeia com toResponse(), que acessa e.getContract().getContractNumber() (linha 190). Como contract é @ManyToOne(fetch = LAZY) e o repositório não usa @EntityGraph nem fetch join, cada lançamento com contrato dispara um SELECT adicional dentro da transação readOnly — em uma página de 20 lançamentos de mensalidade, são 20 queries extras por request.
- **Cenário de falha:** GET .../financial-entries?type=MENSALIDADE com página de 20 itens vinculados a contratos distintos → 1 query de página + 1 count + 20 SELECTs de contracts; sob carga de dashboard financeiro isso degrada latência e satura o pool de conexões.
- **Correção:** Usar @EntityGraph(attributePaths = "contract") num método de override do findAll(Specification, Pageable) no FinancialEntryRepository, ou fazer a projeção via query dedicada com join fetch.

### `notification`

#### ✅ RESOLVIDO · P2 · Listeners de notificação usam @EventListener em vez de @TransactionalEventListener(AFTER_COMMIT) — notificação dispara antes do commit

`notification/application/listener/ContractNotificationListener.java:19` · _Bug/Correção_

> ✅ **Resolvido em `fix/notification-after-commit`** (PR #7, 2026-07-09) — `ContractNotificationListener` e `SinistroNotificationListener` migrados para `@TransactionalEventListener(phase = AFTER_COMMIT)` + `@Async`; auditoria segue síncrona.

- **Problema:** ContractNotificationListener e SinistroNotificationListener (mesma linha 19 em ambos) anotam o handler com @Async("notificationExecutor") + @EventListener simples. Os eventos são publicados DENTRO de métodos @Transactional (ContractService.updateStatus, linha 120, anotado @Transactional na linha 89; SinistroService.updateStatus, linha 164, @Transactional na linha 137), e a submissão ao executor acontece no momento do publishEvent — ou seja, o e-mail (Resend) e o WhatsApp são enviados antes de a transação commitar. Se a transação sofrer rollback depois do publish, o associado é notificado de uma mudança de status que nunca existiu no banco.
- **Cenário de falha:** Em SinistroService.updateStatus, o publishEvent (linha 164) é seguido de sinistroDocumentRepository.findAllBySinistroId + toResponse; se qualquer um desses lançar exceção (ou o commit falhar por erro de flush/conexão), a transação faz rollback, o sinistro continua EM_ANALISE no banco, mas o cliente já recebeu e-mail e WhatsApp dizendo 'Seu sinistro foi aprovado'.
- **Correção:** Trocar @EventListener por @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT) nos dois listeners (mantendo @Async). O AuditLogListener síncrono pode permanecer como está, pois participa da mesma transação.

#### ✅ RESOLVIDO · P2 · notificationExecutor sem política de rejeição — saturação da fila derruba (com rollback) a requisição de mudança de status

`notification/infrastructure/AsyncConfig.java:16` · _Bug/Correção_

> ✅ **Resolvido em `fix/notification-after-commit`** (PR #7, 2026-07-09) — `notificationExecutor` ganhou `RejectedExecutionHandler` que **loga-e-descarta** (em vez de estourar `TaskRejectedException`) + shutdown gracioso (`setWaitForTasksToCompleteOnShutdown(true)` + `setAwaitTerminationSeconds(30)`). Combinado com o AFTER_COMMIT, o submit assíncrono ocorre pós-commit — uma rejeição nunca reverte a mudança de status.

- **Problema:** O ThreadPoolTaskExecutor (core 2, max 5, queue 100) usa a AbortPolicy padrão e não configura RejectedExecutionHandler nem setWaitForTasksToCompleteOnShutdown/awaitTermination. Com @Async, a submissão da task ocorre sincronamente na thread do publisher (a thread HTTP dentro do método @Transactional); quando pool+fila saturam, o submit lança TaskRejectedException, que propaga para ContractService/SinistroService.updateStatus — a transação da mudança de status sofre rollback e o cliente recebe HTTP 500, mesmo a operação de negócio sendo válida. Além disso, cai no handler genérico do GlobalExceptionHandler (500), fora do padrão de erros do projeto. No shutdown (deploy no Fly.io), tasks enfileiradas são descartadas silenciosamente.
- **Cenário de falha:** Resend/WhatsApp fora do ar com timeouts longos → as 5 threads ficam presas em I/O e a fila de 100 enche; a 106ª mudança de status do dia falha com 500 e é revertida no banco por causa de um subsistema de notificação que deveria ser fire-and-forget.
- **Correção:** Definir executor.setRejectedExecutionHandler(new ThreadPoolExecutor.DiscardPolicy()) (ou CallerRunsPolicy) e setWaitForTasksToCompleteOnShutdown(true) + setAwaitTerminationSeconds. Resolver o achado do AFTER_COMMIT também tira a submissão de dentro da transação.

#### ✅ RESOLVIDO · P2 · EmailService.send captura apenas ResendException — erro de template estoura e impede o envio do WhatsApp

> ✅ **Resolvido em `fix/notification-batch-p2`** (PR #41, 2026-07-10) — `EmailService.send` passou a capturar `Exception` (não só `ResendException`), contendo erros de template/builder; além disso o `NotificationService` isola cada canal (`sendEmailSafe`/`sendWhatsAppSafe`) para que a falha de um não suprima o outro.

`notification/application/service/EmailService.java:43` · _Bug/Correção_

- **Problema:** O try/catch em send() cobre somente ResendException. templateEngine.process (linha 30) lança TemplateInputException/TemplateProcessingException (runtime) se o template estiver ausente ou com erro de expressão, e o builder do Resend pode lançar outras RuntimeExceptions. Como NotificationService chama o e-mail ANTES do WhatsApp (NotificationService.java linhas 36-44 e 58-66), qualquer exceção não-Resend aborta o método assíncrono inteiro: o canal WhatsApp — independente do e-mail — nunca é acionado. A exceção some no SimpleAsyncUncaughtExceptionHandler (apenas log).
- **Cenário de falha:** Um typo em templates/email/sinistro-status.html (arquivo que está modificado na working tree) faz templateEngine.process lançar TemplateProcessingException → o associado não recebe nem o e-mail nem a mensagem de WhatsApp da aprovação do sinistro, sem nenhum alerta além de um stack trace em log de thread async.
- **Correção:** Capturar Exception (ou RuntimeException) em EmailService.send, ou isolar cada canal em try/catch dentro do NotificationService para que a falha de um canal não suprima o outro.

#### ✅ RESOLVIDO · P2 · Config de remetente por tenant (V33) existe e é editável via API, mas o envio de e-mail ignora e usa remetente global

> ✅ **Resolvido em `fix/notification-batch-p2`** (PR #41, 2026-07-10) — o `tenantId` (já presente nos eventos) é propagado pelos listeners → `NotificationService` → `EmailService`, que resolve o remetente do tenant (`emailFromAddress`/`emailFromName` da V33) com fallback para o global (`NotificationConfig`). O white-label de e-mail passa a funcionar de fato. (Escopo: e-mail; o remetente por tenant do WhatsApp segue global — parte mais ampla, fora deste achado.)

`notification/application/service/EmailService.java:32` · _Qualidade/Arquitetura_

- **Problema:** A migration V33__add_tenant_email_config.sql criou tenants.email_from_address/email_from_name; Tenant.java (linha 64) mapeia os campos e TenantService.java (linha 146) permite ao OWNER/ADMIN configurá-los via UpdateTenantRequest (e o TenantResponse os expõe). Porém o caminho de envio ignora tudo isso: EmailService monta o 'from' exclusivamente com NotificationConfig (app.notification.from-*, global da plataforma), e NotificationService/os eventos nem propagam o tenantId até o EmailService — embora ContractStatusChangedEvent e SinistroStatusChangedEvent carreguem tenantId/unitId, esses campos são descartados nos listeners. O mesmo vale para o WhatsApp: WhatsAppClient usa app.whatsapp.api-url/api-token globais, enquanto a config por tenant (V34) só é usada pelo módulo whatsapp/ de Flows. Resultado: feature de white-label configurável que não faz nada, e todos os associados de todas as operadoras recebem comunicação com remetente único da plataforma.
- **Cenário de falha:** Operadora X (tenant) configura emailFromAddress='contato@operadorax.com.br' via PATCH do tenant e a API responde 200 refletindo o valor; os e-mails de status de contrato/sinistro dos associados dela continuam saindo com o remetente global app.notification.from-email — a configuração é silenciosamente inócua e a comunicação chega com marca de outra entidade.
- **Correção:** Usar o tenantId já presente nos eventos para carregar o Tenant (ou propagar emailFromAddress/Name no próprio evento) e fazer fallback para NotificationConfig quando o tenant não tiver configuração; ou remover os campos/endpoint até a feature existir de fato.

#### ✅ RESOLVIDO · P2 · Enum NotificationChannel é código morto

> ✅ **Resolvido em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — enum removido (sem referências no código; canais hardcoded no `NotificationService`).

`notification/domain/enums/NotificationChannel.java:3` · _Qualidade/Arquitetura_

- **Problema:** NotificationChannel (EMAIL, WHATSAPP) não é referenciado em nenhum lugar do código-fonte (grep em src/main/java retorna apenas a própria declaração). Não há entidade, DTO ou lógica de roteamento de canal que o use — os canais são hardcoded no NotificationService.
- **Cenário de falha:** Sem falha em runtime; custo é de manutenção — o enum sugere uma abstração de canal que não existe, induzindo futuro contribuidor a procurar um roteamento por canal inexistente.
- **Correção:** Remover o enum, ou usá-lo de fato (ex.: parametrizar preferência de canal por customer/tenant).

### `pricing`

#### ✅ RESOLVIDO · P2 · UpdatePricingRuleRequest sem Bean Validation — valores negativos viram 409 (ou passam) em vez de 400

`pricing/application/dto/UpdatePricingRuleRequest.java:7` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-batch`** (PR #13, 2026-07-09) — `@PositiveOrZero` nos campos monetários (update segue parcial) → valor negativo vira 400.

- **Problema:** O record de update não tem nenhuma constraint (@PositiveOrZero etc.), diferentemente do CreatePricingRuleRequest. monthlyFee/rangeMin negativos só são barrados pela check constraint chk_pricing_positive do banco, que estoura como DataIntegrityViolationException → 409 com mensagem genérica, fora do padrão de validação (400 com detalhe do campo). participationQuota negativa não é validada em lugar nenhum (nem no create, nem no banco) e é persistida.
- **Cenário de falha:** PUT .../pricing-rules/{id} com {"monthlyFee": -100} retorna 409 Conflict (constraint do banco) em vez de 400 Bad Request; {"participationQuota": -500} é aceito e persiste, e a cota de participação negativa aparece nas cotações calculadas via calculatePricing.
- **Correção:** Adicionar @PositiveOrZero em rangeMin/monthlyFee/participationQuota do UpdatePricingRuleRequest (e @PositiveOrZero em participationQuota do CreatePricingRuleRequest), mantendo os campos opcionais.

#### ✅ RESOLVIDO · P2 · @PreAuthorize hasAnyRole('OWNER','ADMIN') bloqueia PLATFORM_ADMIN, contradizendo o invariante de acesso cross-tenant

`pricing/api/PricingRuleController.java:30` · _Qualidade/Arquitetura_

> ✅ **Resolvido em `cb5fa95`** (PR #3, 2026-07-09) — resolvido no codebase inteiro pelo bean `RoleHierarchy` (`PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER`), sem precisar editar os `hasAnyRole(...)` de cada endpoint. Os 4 endpoints de pricing (e todos os demais) passam a aceitar PLATFORM_ADMIN.

- **Problema:** CustomUserDetails (linhas 28-29) concede ao platform admin somente a authority ROLE_PLATFORM_ADMIN, e não há RoleHierarchy configurada no projeto. Assim, os quatro endpoints do PricingRuleController (linhas 30, 40, 52, 64) negam acesso ao PLATFORM_ADMIN com 403 antes mesmo de chegar ao tenantAccessValidator — cujo bypass para platformAdmin (TenantAccessValidator, primeiro if) fica inalcançável. O CLAUDE.md declara que PLATFORM_ADMIN cruza tenants. É um padrão presente em quase todo o codebase (só 1 de 91 @PreAuthorize inclui PLATFORM_ADMIN), mas neste módulo significa que o suporte da plataforma não consegue corrigir regras de preço de um tenant.
- **Cenário de falha:** Usuário com User.platformAdmin=true tenta GET /api/v1/tenants/{qualquer}/units/{unitId}/pricing-rules para dar suporte a uma operadora → 403 Forbidden pelo @PreAuthorize, embora o TenantAccessValidator tenha um bypass explícito para ele.
- **Correção:** Incluir 'PLATFORM_ADMIN' nos hasAnyRole(...) dos endpoints (ou configurar um RoleHierarchy bean PLATFORM_ADMIN > OWNER > ADMIN > MANAGER > SELLER, resolvendo o problema no codebase inteiro).

### `quotation`

#### ✅ RESOLVIDO · P2 · Transições concorrentes sem lock otimista — lost update e trilha de auditoria contraditória

`quotation/application/service/QuotationService.java:169` · _Bug/Correção_

> ✅ **Resolvido em `fix/optimistic-locking`** (PR #10, Fix #4 Parte A, 2026-07-09) — `@Version` no `BaseEntity` (V38, 21 tabelas) faz o optimistic locking valer para toda transição de status; a segunda escrita concorrente da mesma linha falha com 409 em vez de sobrescrever silenciosamente.

- **Problema:** `updateStatus` faz read-validate-write sem `@Version` na entidade (Quotation não tem lock otimista) nem lock pessimista. Duas transações concorrentes leem a mesma cotação PENDING, ambas passam em `validateStatusTransition`, ambas gravam e ambas publicam `QuotationStatusChangedEvent` — last-commit-wins. A corrida APPROVED→CONVERTED duplicada é parcialmente mitigada pelo `uq_contract_quotation` (V25), que degrada em DataIntegrityViolation 409, mas a corrida PENDING→APPROVED vs PENDING→REJECTED não tem nenhuma proteção.
- **Cenário de falha:** Dois gestores abrem a mesma cotação PENDING; um clica em rejeitar e outro em aprovar quase simultaneamente. Ambas as requisições retornam 200, o audit log registra PENDING→REJECTED e PENDING→APPROVED (duas entradas com o mesmo oldStatus), e o estado final depende de qual commit chegou por último — uma cotação com rejectionReason preenchido pode terminar APPROVED.
- **Correção:** Adicionar `@Version` em Quotation (com migration para a coluna) ou carregar com `@Lock(PESSIMISTIC_WRITE)` no finder usado por updateStatus, mapeando OptimisticLockException para 409 no GlobalExceptionHandler.

#### ✅ RESOLVIDO · P2 · Auto-atribuição de vendedor no create pula as checagens de ACTIVE e de vínculo com a unidade

> ✅ **Resolvido em `fix/round-robin-seller-batch-p2`** (PR #40, 2026-07-10) — o branch de auto-atribuição filtra o vendedor por `isSellerEligibleForUnit` (ACTIVE + vinculado à unidade), mesmas regras do branch de `sellerId` explícito; se inelegível, cai no round-robin.

`quotation/application/service/QuotationService.java:101` · _Bug/Correção_

- **Problema:** No branch de auto-atribuição (linhas 99–102), quando o autor tem registro de Seller, ele é atribuído diretamente via `findByUserIdAndTenantId` sem verificar `SellerStatus.ACTIVE` nem `existsBySellerIdAndUnitId` — checagens que o branch de `sellerId` explícito (linhas 91–98) exige. O resultado é inconsistente: as regras valem só quando o vendedor é indicado por parâmetro.
- **Cenário de falha:** Vendedor com status INACTIVE/SUSPENDED, ou vinculado apenas à unidade A, cria uma cotação na unidade B do mesmo tenant: a cotação é atribuída a ele mesmo, furando a fila round-robin da unidade B e permitindo que um vendedor desativado continue recebendo leads que ele próprio cadastra.
- **Correção:** Extrair as validações (ACTIVE + vínculo com a unit) para um helper e aplicá-lo também ao seller resolvido por `findByUserIdAndTenantId`; se falhar, cair no round-robin em vez de auto-atribuir.

#### ✅ RESOLVIDO · P2 · quotationNumber sempre null no QuotationStatusChangedEvent — auditoria de cotação sem identificador legível

> ✅ **Resolvido em `fix/misc-avulsos-batch-p2`** (PR #44, 2026-07-10) — o campo morto `quotationNumber` do evento virou `vehiclePlate`, preenchido com a placa do veículo (identificador humano já disponível, ≤20 chars) e gravado como `entityNumber` na auditoria — a trilha de cotação deixa de aparecer sem identificador.

`quotation/application/service/QuotationService.java:187` · _Bug/Correção_

- **Problema:** O evento é publicado com literal `null` no campo `quotationNumber` (linha 187), e `AuditLogListener.onQuotationStatusChanged` grava esse valor como `entityNumber` do log (AuditLogListener.java linha 69). Contract e Sinistro preenchem `contractNumber`/`claimNumber`; Quotation não tem campo de número na entidade, então o campo do record é permanentemente morto.
- **Cenário de falha:** Operador consulta a trilha de auditoria do tenant: toda linha de mudança de status de cotação aparece sem identificador humano (entity_number null), obrigando a cruzar UUIDs manualmente para saber de qual cotação se trata — enquanto contratos e sinistros mostram 2026-0001/SIN-2026-0001.
- **Correção:** Ou introduzir um número sequencial de cotação (campo + migration, como contrato faz) e propagá-lo no evento, ou preencher com um identificador útil já disponível (ex.: placa do veículo ou nome do cliente), ou remover o campo do record para não simular um dado que nunca existe.

#### ✅ RESOLVIDO · P2 · Criação de contrato acoplada dentro de QuotationService.updateStatus, com IllegalStateException fora do padrão de erros

> ✅ **Resolvido em `fix/refactors-batch-p2`** (PR #45, 2026-07-10) — a criação do contrato no CONVERTED virou `ContractCreationListener` (`@EventListener` síncrono no módulo contract, filtra `newStatus==CONVERTED`), eliminando a dependência `quotation→contract` (removidos o campo/import `ContractService` do `QuotationService`). Mesma atomicidade (roda na tx da transição; falha reverte tudo). `IllegalStateException` de "contrato já existe" já mapeia p/ 409 (Fix #5).

`quotation/application/service/QuotationService.java:197` · _Qualidade/Arquitetura_

- **Problema:** O efeito colateral de CONVERTED (criar contrato) é chamado inline no service (linhas 197–199) em vez de um listener do `QuotationStatusChangedEvent`, contrariando a convenção do projeto ('novo efeito colateral em mudança de status → prefira listener') e criando dependência bidirecional entre os módulos quotation e contract (ContractService importa Quotation; QuotationService importa ContractService). Agravante: `ContractService.createFromQuotation` lança `IllegalStateException` quando já existe contrato, exceção que não tem handler dedicado no GlobalExceptionHandler e cai no genérico 500.
- **Cenário de falha:** Se um contrato já existir para a cotação (ex.: corrida de duas conversões em que a checagem `existsByQuotationId` passou mas o estado divergiu, ou dado legado inconsistente), o cliente recebe 500 'Unhandled exception' em vez de um 409, e o Sentry registra como erro de servidor; além disso o evento CONVERTED já foi publicado antes da criação do contrato, então a ordem lógica evento→efeito fica invertida para futuros listeners.
- **Correção:** Mover a criação do contrato para um listener síncrono do QuotationStatusChangedEvent (filtrando newStatus == CONVERTED) no módulo contract, eliminando a dependência quotation→contract; trocar IllegalStateException por IllegalArgumentException (→400) ou mapear IllegalStateException→409 no GlobalExceptionHandler.

### `seller`

#### ✅ RESOLVIDO · P2 · PUT round-robin config retorna 404 se chamado antes do primeiro GET; GET cria registro (escrita em leitura) com corrida no UNIQUE(unit_id)

`seller/application/service/RoundRobinService.java:70` · _Bug/Correção_

> ✅ **Resolvido em `fix/concurrency-followups`** (PR #14, 2026-07-09) — `getOrCreateConfig` race-safe via `INSERT ... ON CONFLICT (unit_id) DO NOTHING`, usado em `getConfigWithQueue` e `updateConfig` (mata o 404 do PUT-sem-GET e o 409 de GETs concorrentes). Teste `RoundRobinConfigCreationTest`.

- **Problema:** getConfigWithQueue cria a RoundRobinConfig lazicamente (linhas 41-48), mas updateConfig exige que ela já exista e lança EntityNotFoundException (linhas 70-71). O ciclo de vida fica inconsistente: a existência da config depende de alguém ter feito GET antes. Além disso, criar a config dentro de um GET significa efeito colateral de escrita em requisição de leitura, e dois GETs concorrentes na mesma unidade nova disparam dois INSERTs — o UNIQUE(unit_id) da V19 faz um deles falhar com DataIntegrityViolationException (409) numa operação de leitura.
- **Cenário de falha:** Cliente de API (ou frontend novo) chama PUT /api/v1/tenants/{t}/units/{u}/round-robin numa unidade recém-criada sem GET prévio → 404 'Round-robin config not found', embora o recurso seja conceitualmente sempre existente (tem defaults). Alternativamente, dois GETs simultâneos na unidade nova → um retorna 409.
- **Correção:** Aplicar o mesmo orElseGet de criação (ou upsert) em updateConfig, e tratar a corrida do lazy-create (capturar violação e reler).

#### ✅ RESOLVIDO · P2 · reorderQueue aceita subconjunto/duplicatas e gera posições colidindo; posição manual é só tiebreaker e mal afeta quem é o próximo

> ✅ **Resolvido em `fix/round-robin-seller-batch-p2`** (PR #40, 2026-07-10) — **decisão do usuário: a posição manual manda na seleção.** `findActiveInRoundRobinOrder` ordena estritamente por `roundRobinPosition`; `assignNextSeller` faz **rotação posicional** (o escolhido vai para o fim da fila) mantendo o rodízio; `reorderQueue` valida que a lista é exatamente o conjunto da fila ativa (sem duplicatas nem subconjunto). Fila exibida e `isNext` agora consistentes com a seleção.

`seller/application/service/RoundRobinService.java:88` · _Bug/Correção_

- **Problema:** reorderQueue reatribui posições 1..n apenas para os sellerIds enviados, sem validar que a lista cobre toda a fila ativa, não tem duplicatas, e sem tocar nos assignments restantes — que mantêm posições antigas, colidindo com as novas (dois sellers na posição 2). Também reatribui posição a assignment cujo roundRobinPosition era null (seller fora da fila). Agravante: findActiveInRoundRobinOrder ordena por lastAssignmentAt ASC NULLS FIRST antes de roundRobinPosition (SellerUnitAssignmentRepository linha 30), então a posição configurada pelo admin só desempata timestamps idênticos — arrastar um seller para o topo da fila não o torna o próximo, enquanto getConfigWithQueue exibe a fila ordenada por posição com o flag isNext calculado por outra ordenação, apresentando ao admin uma fila contraditória.
- **Cenário de falha:** Fila com sellers A(1), B(2), C(3). Admin envia PUT /queue com sellerIds=[C, A] → C=1, A=2, B continua 2 → posições duplicadas e ordem de exibição indeterminada. Em seguida o admin coloca C na posição 1 esperando que ele receba o próximo lead, mas assignNextSeller escolhe quem tem lastAssignmentAt mais antigo — a reordenação não tem efeito prático e a UI mostra 'next' em outro seller.
- **Correção:** Validar que sellerIds é exatamente o conjunto da fila ativa (sem duplicatas) e decidir a semântica: ou a posição manda na seleção (remover lastAssignmentAt do ORDER BY principal) ou remover os endpoints de reordenação.

#### ✅ RESOLVIDO · P2 · changeStatus de vendedor sem validateStatusTransition e sem publicação de ApplicationEvent (sem auditoria)

> ✅ **Resolvido em `fix/round-robin-seller-batch-p2`** (PR #40, 2026-07-10) — `changeStatus` ganhou `validateStatusTransition` (máquina de estados ACTIVE↔INACTIVE/VACATION, rejeita no-op mesmo→mesmo que reembaralhava a fila) e publica `SellerStatusChangedEvent`, consumido pelo `AuditLogListener` (novo `AuditEntityType.SELLER`) — desativações/reativações agora deixam trilha de auditoria.

`seller/application/service/SellerService.java:167` · _Qualidade/Arquitetura_

- **Problema:** O padrão do projeto (CLAUDE.md e demais módulos: Quotation/Contract/Sinistro) exige validateStatusTransition no service e publicação de evento de domínio para auditoria síncrona via AuditLogListener. changeStatus aplica qualquer transição sem validação (ACTIVE→ACTIVE reembaralha posições da fila empurrando o seller para o fim; INACTIVE→INACTIVE re-registra deactivatedAt) e não publica evento — desativações/reativações de vendedor não deixam trilha de auditoria.
- **Cenário de falha:** Admin desativa um vendedor com carteira de leads pendentes; nenhuma linha aparece no audit log e nenhuma notificação é disparada. Um PATCH repetido com status ACTIVE em seller já ativo realoca silenciosamente sua posição no round-robin para o fim de todas as filas.
- **Correção:** Adicionar validateStatusTransition(current, next) no padrão dos demais services e publicar um SellerStatusChangedEvent consumido pelo AuditLogListener/NotificationService.

#### ✅ RESOLVIDO · P2 · Configurações method (LOAD_BALANCE/PERFORMANCE/SPEED) e notifyWhenAllOverloaded são gravadas via API mas nunca aplicadas

> ✅ **Resolvido em `fix/round-robin-seller-batch-p2`** (PR #40, 2026-07-10) — **decisão do usuário: remover a config morta.** Campos `method` e `notifyWhenAllOverloaded` removidos do request/response/entidade + migration **V43** dropa as colunas; enum `RoundRobinMethod` (morto) removido. A API deixa de mentir — só rodízio por posição + `skipOverloaded`/`pendingLeadLimit` valem.

`seller/application/service/RoundRobinService.java:119` · _Qualidade/Arquitetura_

- **Problema:** assignNextSeller lê apenas pendingLeadLimit e skipOverloaded da RoundRobinConfig; config.getMethod() (enum RoundRobinMethod com SEQUENTIAL/LOAD_BALANCE/PERFORMANCE/SPEED) e notifyWhenAllOverloaded nunca são consultados em lugar nenhum do código. O PUT /round-robin aceita e persiste esses campos, criando configuração morta: o tenant acredita ter mudado o algoritmo de distribuição ou habilitado alerta de sobrecarga, mas o comportamento é sempre o mesmo (menos-recente + fallback silencioso para o primeiro da fila nas linhas 142-144).
- **Cenário de falha:** Operadora configura method=LOAD_BALANCE e notifyWhenAllOverloaded=true; todos os vendedores atingem o pendingLeadLimit → assignNextSeller silenciosamente atribui ao primeiro da fila ignorando o limite, nenhuma notificação é emitida e o método de distribuição permanece o default — comportamento divergente do que a API reporta como configurado.
- **Correção:** Implementar os métodos de distribuição e o alerta de sobrecarga, ou remover os campos do request/entidade (com migration) até que existam, evitando contrato de API mentiroso.

#### ✅ RESOLVIDO · P2 · assignNextSeller recebe QuotationRepository como parâmetro de método em vez de dependência injetada

> ✅ **Resolvido parcialmente em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — `assignNextSeller` passou a **injetar** `QuotationRepository` via construtor (`@RequiredArgsConstructor`), removendo o repositório da assinatura do caso de uso. **Pendente (Lote 5 — round-robin):** o lock pessimista/`@Version` para serializar a atribuição por unidade e evitar lost-update no rodízio.

`seller/application/service/RoundRobinService.java:116` · _Qualidade/Arquitetura_

- **Problema:** assignNextSeller(UUID, UUID, QuotationRepository) recebe um repositório de outro módulo como argumento (passado pelo QuotationService nas linhas 102-104 de QuotationService.java), aparente workaround de dependência circular. Isso vaza infraestrutura pela assinatura do caso de uso, permite que qualquer chamador injete um repositório arbitrário e quebra o padrão DDD-lite do projeto (dependências via construtor @RequiredArgsConstructor). Também não há nenhum lock/controle de concorrência: duas cotações simultâneas na mesma unidade leem a mesma fila e escolhem o mesmo vendedor antes do update de lastAssignmentAt ser visível.
- **Cenário de falha:** Duas requisições concorrentes de criação de cotação na mesma unidade executam findActiveInRoundRobinOrder antes de qualquer commit → ambas selecionam o mesmo seller e incrementam assignmentCount com lost update (read-modify-write sem lock), distorcendo o rodízio.
- **Correção:** Extrair a checagem de pending count para uma abstração no módulo seller (ou injetar o repositório via construtor/ObjectProvider) e usar lock pessimista (SELECT ... FOR UPDATE na fila) ou @Version para serializar a atribuição por unidade.

### `shared`

#### ✅ RESOLVIDO · P2 · StorageService grava todos os arquivos (incl. documentos de sinistro) com ACL PUBLIC_READ no bucket S3

`shared/infrastructure/StorageService.java:56` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/sinistro-storage-robustness`** (PR #27, 2026-07-10) — removidos `ObjectCannedACL.PUBLIC_READ` do `PutObjectRequest` e o `putObjectAcl` de reforço; objetos ficam **privados**, servidos só pelo proxy da API. Removido também o `getPublicUrl()` morto (retornava null, sem callers).

- **Problema:** store() usa ObjectCannedACL.PUBLIC_READ no PutObjectRequest e ainda reforça com putObjectAcl logo depois (linhas 62-70). O SinistroService usa esse mesmo StorageService para documentos de sinistro (BO, fotos, CNH) — dados sensíveis ficam world-readable direto no bucket, fora do proxy da API. O irônico é que getPublicUrl() (linha 87) retorna null e tudo é servido via proxy /files/{id}, então a ACL pública não serve a nenhum caso de uso do código — é só superfície de exposição.
- **Cenário de falha:** Bucket em provedor que honra ACLs (ou bucket com public access habilitado): qualquer pessoa que descubra/adivinhe a key (tenantId/pasta/uuid_nomeoriginal — o nome original vaza no sufixo) baixa documentos de sinistro de qualquer tenant direto do storage, sem passar pela API.
- **Correção:** Remover ObjectCannedACL.PUBLIC_READ e o putObjectAcl; manter objetos privados e servir exclusivamente pelo proxy (ou presigned URLs com TTL curto). Remover getPublicUrl() morto.

#### ✅ RESOLVIDO · P2 · Endpoints públicos de lookup e cotação aceitam unidades desativadas (sem checagem de active)

> ✅ **Resolvido em `fix/public-whatsapp-robustness-p2`** (PR #42, 2026-07-10) — o novo `PublicQuotationService` resolve a unidade via `findByIdAndActive(unitId, true)` (finder novo) em `lookupVehicle` e `createQuotation` → unidade inativa retorna 404 e fecha o funil público.

`shared/api/PublicController.java:71` · _Bug/Correção_

- **Problema:** getUnitBySlug exige active=true (findBySlugAndActive, linha 44), mas lookupVehicle (linha 59) e createQuotation (linha 71) usam unitRepository.findById(unitId) sem verificar unit.isActive(). Como o UUID da unidade já foi exposto publicamente pelo endpoint de slug enquanto ela estava ativa, desativar a unidade não fecha o funil público.
- **Cenário de falha:** Operadora desativa uma filial (active=false). Landing pages antigas ou atacantes que guardaram o unitId continuam criando cotações e consultando placas (custo de API externa PowerCRM/WDAPI) naquela unidade desativada — cotações caem no round-robin de vendedores de uma filial que não existe mais.
- **Correção:** Trocar findById por um finder que valide active=true (ex. findByIdAndActive(unitId, true)) nos dois endpoints, retornando 404 para unidade inativa.

#### ✅ RESOLVIDO · P2 · Content-Disposition montado por concatenação com originalFilename controlado pelo usuário

`shared/api/FileController.java:49` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-hardening-batch`** (PR #20, 2026-07-10) — novo `Sanitizer.headerFilename()` remove CR/LF, caracteres de controle, aspas e barras antes de concatenar o filename no header (fallback `"download"`). Aplicado aqui e no `SinistroController`.

- **Problema:** download() concatena result.filename() (o originalFilename enviado no upload, sem sanitização) dentro de aspas no header Content-Disposition. Um filename contendo aspas quebra o header; contendo CR/LF faz o Tomcat rejeitar o header com IllegalArgumentException → 500 no download. Além disso, filenames não-ASCII (comuns em pt-BR: acentos) geram header inválido por RFC, com comportamento imprevisível entre browsers.
- **Cenário de falha:** Usuário faz upload de arquivo chamado 'laudo"teste.pdf' (upload aceito — nenhuma validação de filename). Todo GET público /api/v1/tenants/{t}/files/{id} desse arquivo passa a falhar com 500 (header malformado), tornando o documento permanentemente inacessível via proxy.
- **Correção:** Usar ContentDisposition.inline().filename(name, StandardCharsets.UTF_8).build() do Spring (que faz escaping e filename* RFC 5987), ou sanitizar o originalFilename no upload (remover aspas, CR/LF e caracteres de controle).

#### ✅ RESOLVIDO · P2 · Download público de documentos com Cache-Control: public, immutable — arquivos sensíveis cacheáveis em proxies compartilhados

`shared/api/FileController.java:50` · _Segurança/Multi-tenant_

> ✅ **Resolvido em `fix/mechanical-p2-hardening-batch`** (PR #20, 2026-07-10) — `Cache-Control` mudou de `public` → `private, max-age=31536000, immutable`: mantém o cache no navegador do usuário mas impede o cache em proxies compartilhados.

- **Problema:** GET /api/v1/tenants/{t}/files/{id} é permitAll (SecurityConfig linha 40) e responde com Cache-Control: public, max-age=31536000, immutable. A única proteção é a não-adivinhação do UUID, mas a resposta explicitamente autoriza CDNs/proxies corporativos a armazenar o conteúdo por 1 ano — documentos de sinistro (CNH, BO, fotos) servidos por esse proxy ficam retidos em caches intermediários mesmo após exclusão do arquivo (delete remove do S3/DB mas não invalida caches). Nota: o padrão permitAll /api/v1/tenants/*/files/* também cobre o DELETE, que fica protegido apenas pelo @PreAuthorize (camada única).
- **Cenário de falha:** Associado acessa documento de sinistro atrás de proxy corporativo; o PDF com CNH fica no cache compartilhado por 1 ano. Tenant exclui o arquivo (LGPD) → DELETE remove do bucket, mas qualquer usuário do mesmo proxy ainda obtém o documento do cache.
- **Correção:** Usar Cache-Control: private (ou no-store para documentos sensíveis); considerar exigir autenticação no download e emitir presigned URLs de curta duração para casos que precisem ser públicos (ex. logo do tenant).

#### ✅ RESOLVIDO · P2 · Upload grava no S3 antes do commit da transação — objetos órfãos em caso de rollback (ex. folder > 100 chars)

`shared/application/service/FileService.java:48` · _Bug/Correção_

> ✅ **Resolvido em 2 PRs** — (PR #27) `folder` validado (≤100 + `safePathSegment`) antes do `store()`, matando o gatilho concreto; (PR #28, `fix/s3-transaction-consistency`, 2026-07-10) `StorageService.deleteOnRollback` registra uma `TransactionSynchronization` que apaga o objeto recém-gravado se a transação sofrer rollback — elimina o órfão no caso geral. Aplicado em `FileService.upload` e `SinistroService.addDocument`. Teste `StorageServiceTransactionTest`.

- **Problema:** upload() (@Transactional) chama storageService.store() e depois fileResourceRepository.save(). O parâmetro folder não é validado em tamanho (coluna folder VARCHAR(100), storedPath VARCHAR(500) na V31): um folder longo faz o INSERT falhar com DataIntegrityViolationException DEPOIS do PUT no S3 — a transação faz rollback, mas o objeto fica órfão no bucket para sempre. O inverso ocorre em delete() (linha 78): o objeto S3 é apagado antes do DELETE no banco; se a transação falhar no commit, sobra uma linha em file_resources apontando para objeto inexistente (download passa a dar 500 NoSuchKey em vez de 404).
- **Cenário de falha:** POST /files com folder de 150 caracteres: arquivo é gravado no S3, INSERT viola varchar(100) → 409 ao cliente, rollback do DB, objeto órfão no bucket (custo/lixo acumulado; irrecuperável pois não há registro). 
- **Correção:** Validar folder (tamanho <=100, whitelist de caracteres) antes do store; mover as operações S3 para depois do commit (TransactionSynchronization.afterCommit) ou aceitar a ordem atual apenas com job de reconciliação de órfãos. No delete, apagar do S3 após o commit.

#### ✅ RESOLVIDO · P2 · folder e originalFilename entram sem sanitização na key do S3 (segmentos '../', '/', tamanho ilimitado)

`shared/infrastructure/StorageService.java:48` · _Segurança/Multi-tenant_ · **PLAUSÍVEL**

> ✅ **Resolvido em `fix/sinistro-storage-robustness`** (PR #27, 2026-07-10) — novo `Sanitizer.safePathSegment()` (whitelist `[A-Za-z0-9._-]`, colapsa `..`, trunca em 100) aplicado ao `originalFilename` na composição da key (`StorageService.store`) e ao `folder` no `FileService.upload`. Defesa em profundidade contra escapar do prefixo do tenant. Teste `SanitizerTest`.

- **Problema:** store() monta key = subPath + "/" + UUID + "_" + file.getOriginalFilename(), onde subPath inclui o parâmetro folder do request (FileService linha 44-46) e originalFilename vem do cliente. Nenhum dos dois é sanitizado: podem conter '/', '..', caracteres de controle. No S3 real as keys são literais (traversal não resolve), mas em provedores S3-compatíveis que normalizam paths (MinIO com FS antigo, gateways) ou numa futura implementação em filesystem, 'folder=../{outroTenantId}' escaparia do prefixo do tenant. O prefixo tenantId como única fronteira de isolamento no bucket merece defesa em profundidade.
- **Cenário de falha:** Upload com folder="../11111111-2222-...-outrotenant" contra um storage S3-compatível que normaliza paths: objeto é gravado sob o prefixo de outro tenant, poluindo/colidindo com o namespace alheio.
- **Correção:** Sanitizar folder e originalFilename (whitelist [a-zA-Z0-9._-], rejeitar '/' e '..', truncar tamanho) antes de compor a key — o util shared/util/Sanitizer é o lugar natural para um safePathSegment().

#### ✅ RESOLVIDO · P2 · PublicController viola o padrão de controller fino: repositório injetado, entidade JPA acessada e @Transactional na camada de API

> ✅ **Resolvido em `fix/public-whatsapp-robustness-p2`** (PR #42, 2026-07-10) — extraído `PublicQuotationService` (application) que resolve a unidade ativa, aplica o fallback de lead e monta o `CreateQuotationRequest`; `@Transactional` e o acesso a entidades saíram da API. O `PublicController` ficou fino (só delegação); DTOs movidos para `shared/application/dto`.

`shared/api/PublicController.java:36` · _Qualidade/Arquitetura_

- **Problema:** O controller injeta UnitRepository diretamente, carrega entidades Unit/Tenant, usa @Transactional(readOnly=true) no handler (linha 42) para navegar unit.getTenant() e monta regra de negócio no próprio controller (fallback de e-mail na linha 76, construção do CreateQuotationRequest com 22 posições, linhas 74-88). Isso contraria o padrão do projeto (controllers finos que validam acesso e delegam ao service) e espalha a lógica do funil público entre camadas — qualquer mudança no CreateQuotationRequest quebra silenciosamente o mapeamento posicional aqui.
- **Cenário de falha:** Dev adiciona um campo no meio do record CreateQuotationRequest: o construtor posicional de 22 argumentos do PublicController compila se os tipos coincidirem (vários BigDecimal/String adjacentes) mas com valores trocados — cotações públicas persistidas com adesao no lugar de monthlyFee.
- **Correção:** Extrair um PublicQuotationService (application layer) que resolva a Unit ativa, aplique o fallback de lead e monte o CreateQuotationRequest; deixar o controller só com validação e delegação. Trocar a construção posicional por builder ou factory method nomeado.

### `sinistro`

#### ✅ RESOLVIDO · P2 · Race condition na geração do claim number (MAX+1 sem lock) causa 409 em criações concorrentes

`sinistro/application/service/SinistroService.java:245` · _Bug/Correção_

> ✅ **Resolvido em `fix/atomic-number-sequence`** (PR #11, Fix #4 Parte B, 2026-07-09) — mesmo contador atômico `number_sequence` (scope `CLAIM`) via upsert `ON CONFLICT DO UPDATE ... RETURNING`, no lugar do `MAX+1`. V39 semeia o MAX atual dos sinistros.

- **Problema:** generateClaimNumber faz SELECT MAX(sequence)+1 (findMaxSequenceForTenantAndYear, SinistroRepository.java:32-34) sem qualquer lock ou serialização. Duas transações concorrentes leem o mesmo MAX e tentam inserir o mesmo claim_number; a constraint uq_claim_number_tenant (V26, linha 22) rejeita a segunda com DataIntegrityViolationException, que o GlobalExceptionHandler converte em 409 para uma requisição perfeitamente válida — sem retry.
- **Cenário de falha:** Dois atendentes do mesmo tenant registram sinistros simultaneamente (ou o mesmo usuário faz double-click): ambas as transações leem MAX=41, ambas montam SIN-2026-0042; o segundo INSERT viola uq_claim_number_tenant e o usuário recebe 409 Conflict sem explicação, perdendo o formulário preenchido.
- **Correção:** Usar uma sequence do Postgres por tenant/ano, ou SELECT ... FOR UPDATE numa linha de contador, ou capturar DataIntegrityViolationException e regenerar o número com retry (ex.: @Retryable).

#### ✅ RESOLVIDO · P2 · Header Content-Disposition montado por concatenação com filename controlado pelo cliente

`sinistro/api/SinistroController.java:126` · _Bug/Correção_

> ✅ **Resolvido em `fix/mechanical-p2-hardening-batch`** (PR #20, 2026-07-10) — filename sanitizado com `Sanitizer.headerFilename()` (mesmo fix do `FileController`), neutralizando CR/LF/aspas/barras.

- **Problema:** downloadDocument monta o header com "attachment; filename=\"" + document.getOriginalFilename() + "\"" — e originalFilename vem direto do multipart do upload (SinistroService.addDocument, linha 200), sem sanitização. Aspas duplas no nome do arquivo quebram a sintaxe do header; nomes com caracteres não-ASCII geram header inválido ou comportamento inconsistente entre browsers.
- **Cenário de falha:** Usuário sobe arquivo com nome 'laudo".pdf"; x="a.html' — no download, o header vira attachment; filename="laudo".pdf"; x="a.html", corrompendo o parsing do Content-Disposition; browsers podem salvar com nome/extensão inesperados (vetor de reflected file download). Nomes com acento (comuns em pt-BR, ex.: 'boletim_ocorrência.pdf') produzem header fora da RFC.
- **Correção:** Usar ContentDisposition.attachment().filename(document.getOriginalFilename(), StandardCharsets.UTF_8).build() do Spring, que escapa e emite filename* corretamente.

#### ✅ RESOLVIDO · P2 · deleteDocument apaga o arquivo do storage antes do delete no banco e permite excluir evidências de sinistro encerrado

`sinistro/application/service/SinistroService.java:220` · _Bug/Correção_

> ✅ **Resolvido em 2 PRs** — (PR #27) guarda de status no `deleteDocument` (bloqueia excluir documentos de sinistro PAGO/NEGADO), teste `SinistroServiceDeleteDocumentTest`; (PR #28, `fix/s3-transaction-consistency`, 2026-07-10) o delete no banco vem primeiro e o objeto S3 só é apagado via `StorageService.deleteAfterCommit` (`TransactionSynchronization.afterCommit`) — rollback deixa banco e arquivo consistentes. Aplicado em `SinistroService.deleteDocument` e `FileService.delete`. Teste `StorageServiceTransactionTest`/`FileServiceDeleteTest`.

- **Problema:** Dentro da @Transactional, storage.delete(storedPath) roda antes de sinistroDocumentRepository.delete (linhas 220-223). Se o delete no banco falhar ou a transação sofrer rollback por qualquer motivo posterior, o arquivo já foi removido do S3 mas a linha em sinistro_documents permanece — metadado órfão. Além disso, addDocument bloqueia anexos em sinistro PAGO/NEGADO (linha 184-186), mas deleteDocument não tem a mesma guarda: documentos de um sinistro já pago (evidências que justificaram o pagamento) podem ser apagados permanentemente por ADMIN/MANAGER.
- **Cenário de falha:** 1) Rollback da transação após o storage.delete (ex.: falha de conexão no commit): o registro reaparece no banco apontando para arquivo inexistente; o próximo download lança erro do StorageService → 500. 2) MANAGER exclui o laudo de um sinistro PAGO meses depois — o dossiê que embasou o pagamento some sem trilha do conteúdo.
- **Correção:** Inverter a ordem (delete no banco primeiro, storage.delete após commit — ex.: TransactionSynchronization.afterCommit ou listener), e replicar em deleteDocument a mesma guarda de status encerrado usada em addDocument.

#### ✅ RESOLVIDO · P2 · Validação de entrada incompleta: occurredAt aceita data futura e valores monetários aceitam negativos

`sinistro/application/dto/CreateSinistroRequest.java:15` · _Bug/Correção_

> ✅ **Resolvido em `fix/sinistro-storage-robustness`** (PR #27, 2026-07-10) — `@PastOrPresent` em `occurredAt`, `@Positive` em `estimatedAmount` (CreateSinistroRequest) e em `approvedAmount` (UpdateSinistroStatusRequest). `@Valid` já aplicado nos handlers → data futura/valor negativo agora falham com 400 na validação. Teste `RequestValidationTest`.

- **Problema:** occurredAt só tem @NotNull — sem @PastOrPresent, aceita-se registrar um sinistro que 'ocorreu' no futuro. estimatedAmount (linha 17) e approvedAmount em UpdateSinistroStatusRequest.java:10 não têm @Positive/@DecimalMin — um valor aprovado negativo ou zero passa pela validação de updateStatus (que só checa null, SinistroService.java:146) e chega ao banco.
- **Cenário de falha:** PUT /status com {"status":"APROVADO","approvedAmount":-5000} é aceito, o evento SinistroStatusChangedEvent dispara notificação ao associado com valor aprovado negativo, e o registro persiste corrompendo relatórios financeiros. POST com occurredAt em 2030 cria sinistro com data de ocorrência futura.
- **Correção:** Adicionar @PastOrPresent em occurredAt e @Positive (ou @DecimalMin("0.01")) em estimatedAmount e approvedAmount.

#### ✅ RESOLVIDO · P2 · N+1 queries na listagem: uma consulta de documentos por sinistro da página

> ✅ **Resolvido em `fix/listing-n-plus-1-p2`** (PR #36, 2026-07-10) — documentos da página buscados em UMA query (`findAllBySinistroIdIn` + `groupingBy`) e `@EntityGraph {contract,customer,vehicle}` no `findAll(spec,pageable)` mata o N+1 das associações ToOne do `toResponse`.

`sinistro/application/service/SinistroService.java:116` · _Qualidade/Arquitetura_

- **Problema:** list() mapeia a página chamando sinistroDocumentRepository.findAllBySinistroId(s.getId()) para cada elemento (linhas 116-119). Com o page size default de 20, cada listagem executa 1 query de sinistros + 20 queries de documentos, além dos selects LAZY de contract/customer/vehicle disparados por toResponse para cada linha.
- **Cenário de falha:** Painel de sinistros de uma unidade com paginação 20 gera 60+ queries por request (docs + LAZY de 3 associações por linha); sob uso normal de várias operadoras, a latência do endpoint de listagem degrada e o pool de conexões satura.
- **Correção:** Buscar os documentos em lote (findAllBySinistroIdIn(pageIds) agrupando em Map) — ou omitir documentos na listagem, mantendo-os só no getById — e usar @EntityGraph/fetch join para contract/customer/vehicle na Specification.

#### ✅ RESOLVIDO · P2 · Controller de download faz o scoping na segunda chamada e expõe entidade JPA fora do service

> ✅ **Resolvido em `fix/refactors-batch-p2`** (PR #45, 2026-07-10) — `SinistroService.downloadDocument` unificado num só método que valida o escopo ANTES de acessar o documento e devolve um record `DocumentDownload(resource, filename, contentType)`; `findDocumentOrThrow` removido da API pública. O controller não recebe mais a entidade JPA nem refaz a query do documento. (O escopo por unit+seller já havia sido fechado no PR #21.)

`sinistro/api/SinistroController.java:120` · _Qualidade/Arquitetura_

- **Problema:** downloadDocument chama primeiro sinistroService.findDocumentOrThrow(sinistroId, docId) — método público que NÃO valida que o sinistro pertence à unit (SinistroService.java:238-241) — e só depois downloadDocument(unitId, ...), que refaz a mesma busca do documento (linha 230) e aí valida a unit. A proteção de escopo depende da ordem das duas chamadas no controller: qualquer futuro chamador de findDocumentOrThrow isolado (ou uma reordenação) vira um furo de isolamento. Além disso o controller recebe a entidade JPA SinistroDocument e monta headers com ela, violando o padrão 'nunca expor entidades JPA' e duplicando a query do documento.
- **Cenário de falha:** Um novo endpoint (ex.: GET /documents/{docId}/metadata) reutiliza findDocumentOrThrow por parecer o método pronto — e passa a servir metadados de documentos de qualquer unit/tenant apenas com o par sinistroId+docId, sem nenhum scoping.
- **Correção:** Unificar num único método de service (ex.: DocumentDownload download(unitId, sinistroId, docId) retornando record com resource+filename+contentType), que valida o escopo antes de qualquer acesso, e remover findDocumentOrThrow da API pública do service.

#### ✅ RESOLVIDO · P2 · Código morto no SinistroRepository: quatro finders paginados não usados

> ✅ **Resolvido em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — removidos os quatro finders (`findAllByUnitId`/`AndStatus`/`AndContractId`/`AndType`) e os imports `Page`/`Pageable`/`SinistroType` órfãos; mantidos `findByIdAndUnitId`, os `countBy*` e a `@Query` de sequência.

`sinistro/domain/repository/SinistroRepository.java:18` · _Qualidade/Arquitetura_

- **Problema:** findAllByUnitId, findAllByUnitIdAndStatus, findAllByUnitIdAndContractId e findAllByUnitIdAndType (linhas 18-24) não têm nenhum chamador no código de produção — o service migrou a listagem para JpaSpecificationExecutor + DataScopeSpecs (grep confirma que só os countBy* são usados, pelo DashboardService). Eles também não combinam filtros entre si nem aplicam a restrição de SELLER, então reutilizá-los seria um retrocesso.
- **Cenário de falha:** Um desenvolvedor futuro usa findAllByUnitIdAndStatus por parecer o caminho pronto e perde a restrição ownedBySellerViaContract da role SELLER, reintroduzindo vazamento intra-unit na listagem.
- **Correção:** Remover os quatro finders paginados, mantendo findByIdAndUnitId, os countBy* e a @Query de sequência.

### `vehicle`

#### ✅ RESOLVIDO · P2 · Token da WDAPI embutido na URL vaza em logs e potencialmente no corpo do 502 via mensagem de exceção

> ✅ **Resolvido em `fix/security-hardening-batch-p2`** (PR #43, 2026-07-10) — o catch lança `ExternalApiException("WDAPI FIPE request failed", e)` com mensagem **fixa** (a causa fica só no stacktrace/cause) — a URL com o token no path não vai mais para o log nem para o corpo do 502.

`vehicle/infrastructure/WdApiFipeClient.java:58` · _Segurança/Multi-tenant_

- **Problema:** O token de API é passado como segmento de path (`/consulta/{plate}/{token}`, linha 54) e o catch genérico concatena `e.getMessage()` na `ExternalApiException` (linha 58). Para falhas de I/O, o `ResourceAccessException` do Spring inclui a URL completa na mensagem ('I/O error on GET request for "https://wdapi2.com.br/consulta/ABC1D23/<token>"'). Essa mensagem é logada em `VehicleLookupService` (linha 65, log.error) e, como `ExternalApiException` é mapeada no GlobalExceptionHandler para 502 com `ex.getMessage()` no corpo (`ErrorResponse.of(502, "Bad Gateway", ex.getMessage())`), qualquer uso futuro do client fora do try/catch do lookup devolve o segredo ao cliente HTTP.
- **Cenário de falha:** WDAPI fica fora do ar (connection timeout). O log de erro da aplicação (e o Sentry) passa a conter o token da WDAPI em texto claro na URL; se o client for reutilizado por outro service sem catch local, o token aparece no body do 502 retornado ao usuário.
- **Correção:** Não concatenar `e.getMessage()` cru — usar mensagem fixa ('WDAPI FIPE request failed') mantendo a causa apenas como `cause` para stacktrace, e/ou sanitizar o token da mensagem. Se a API permitir, enviar o token via header em vez de path.

#### ✅ RESOLVIDO · P2 · ExternalApiException no pacote vehicle.infrastructure cria dependência invertida shared -> vehicle

`vehicle/infrastructure/ExternalApiException.java:3` · _Qualidade/Arquitetura_

> ✅ **Resolvido em `fix/global-exception-handler`** (PR #9, Fix #5, 2026-07-09) — `ExternalApiException` movida para `shared/exception`; imports atualizados em `VehicleLookupService`/`WdApiFipeClient`/`PowerCrmClient`. O `GlobalExceptionHandler` não depende mais de `vehicle`.

- **Problema:** `ExternalApiException` é o tipo transversal mapeado para 502 pelo `GlobalExceptionHandler` (shared/exception/GlobalExceptionHandler.java linha 4 importa `...vehicle.infrastructure.ExternalApiException`). Isso inverte a direção de dependência do DDD-lite: o módulo `shared` depende de um módulo de domínio, e qualquer outro módulo com integração externa (whatsapp, notification, FIPE futuro) que queira a semântica 502 precisa importar do módulo vehicle.
- **Cenário de falha:** Um novo client externo (ex.: no módulo whatsapp) lança sua própria exceção ou importa a do vehicle: no primeiro caso cai no handler genérico como 500 (fora do padrão de erros do projeto); no segundo, acopla o módulo whatsapp ao módulo vehicle sem relação de domínio.
- **Correção:** Mover `ExternalApiException` para `shared/exception/` (mantendo o mapeamento 502 no GlobalExceptionHandler) e atualizar os imports em PowerCrmClient, WdApiFipeClient e VehicleLookupService.

#### ✅ RESOLVIDO · P2 · VehicleService.create com 12 parâmetros posicionais, 8 deles String adjacentes

> ✅ **Resolvido em `fix/misc-avulsos-batch-p2`** (PR #44, 2026-07-10) — `create(UUID, UUID, CreateVehicleData)` recebe um record único; o call-site do `QuotationService` monta o `CreateVehicleData`. Uma transposição de campos (fuel/color) deixa de compilar silenciosamente.

`vehicle/application/service/VehicleService.java:28` · _Qualidade/Arquitetura_

- **Problema:** `create(UUID, UUID, String plate, String brand, String model, String year, BigDecimal, String fipeCode, String fuel, String color, ...)` tem sequência longa de Strings do mesmo tipo. O call-site em `QuotationService` (linha 81) já passa 12 argumentos posicionais; uma transposição (ex.: fuel <-> color, brand <-> model) compila sem erro e só aparece como dado errado persistido.
- **Cenário de falha:** Um refactor futuro no QuotationService troca a ordem de `request.fuel()` e `request.color()` na chamada — o código compila, os testes de tipo passam, e todos os veículos novos são gravados com combustível e cor invertidos até alguém notar no painel.
- **Correção:** Introduzir um record `CreateVehicleData` (ou reutilizar um DTO do módulo) como parâmetro único de `create`, alinhado ao padrão de DTOs record do projeto.

### `whatsapp`

#### ✅ RESOLVIDO · P2 · NPE em entry.changes() nulo — payload malformado no endpoint público derruba o handler com 500

> ✅ **Resolvido em `fix/public-whatsapp-robustness-p2`** (PR #42, 2026-07-10) — guarda `if (entry.changes() == null) return;` no webhook e `case null -> ping()` no switch de `screen` do `WhatsAppFlowsExchangeService` — payload público malformado não derruba mais o handler.

`whatsapp/application/service/WhatsAppWebhookService.java:48` · _Bug/Correção_

- **Problema:** processRawEvent checa payload.entry() nulo/vazio (linha 42) mas não checa entry.changes() antes de entry.changes().forEach(...) na linha 48. Como o endpoint é público e o parse acontece antes de qualquer validação de assinatura, qualquer um consegue provocar a NPE. Análogo: WhatsAppFlowsExchangeService.process linha 70 faz switch(request.screen()) sem case null — um payload data_exchange decifrável com screen ausente lança NPE.
- **Cenário de falha:** POST não autenticado em /api/v1/public/whatsapp/webhook com body {"object":"x","entry":[{"id":"1"}]} → entry.changes() == null → NullPointerException → 500 (e, se viesse da Meta, reentrega em loop).
- **Correção:** Guardar com if (entry.changes() == null) return; e adicionar case null (ou Objects.requireNonNullElse) no switch de screen do exchange.

#### ✅ RESOLVIDO · P2 · Falha no envio do Flow é engolida e a sessão PENDING fica presa por 2h

> ✅ **Resolvido em `fix/public-whatsapp-robustness-p2`** (PR #42, 2026-07-10) — `handleIncomingMessage` verifica o retorno de `sendFlowMessage` e, se null (envio falhou), remove a sessão recém-criada (não fica PENDING 2h apontando p/ Flow inexistente). Migration **V44** cria índice único parcial `(customer_phone, unit_id) WHERE status='PENDING'` (com dedup prévio) e `createSession` usa `saveAndFlush` p/ a corrida falhar antes de disparar um segundo Flow. Follow-up de menor impacto: mover a chamada HTTP para fora da transação.

`whatsapp/application/service/WhatsAppFlowSessionService.java:60` · _Bug/Correção_

- **Problema:** handleIncomingMessage cria e persiste a sessão PENDING e depois chama cloudApiClient.sendFlowMessage, que captura qualquer exceção e retorna null (WhatsAppCloudApiClient:153-156). O retorno é ignorado: se o envio falhar (token expirado, Flow não publicado, rate limit da Meta), a sessão permanece PENDING por 2h e toda mensagem seguinte do cliente cai no ramo de 'lembrete' (linhas 48-57), apontando para um Flow que nunca chegou. Há também uma corrida: duas mensagens quase simultâneas do mesmo cliente passam ambas pelo findFirstBy... antes do commit e disparam dois Flows/sessões (nenhuma constraint única parcial em (customer_phone, unit_id) WHERE status='PENDING' na V36). Nota: as chamadas HTTP externas rodam dentro da transação, segurando a conexão do pool durante o round-trip com a Meta.
- **Cenário de falha:** Tenant com whatsappAccessToken expirado: cliente manda 'oi' → sessão criada, envio falha silenciosamente → cliente manda 'oi' de novo → recebe 'seu formulário ainda está aberto' referindo-se a um Flow inexistente, repetindo por 2 horas sem qualquer alerta.
- **Correção:** Verificar o retorno de sendFlowMessage e, se null, deletar/expirar a sessão recém-criada (ou só persistir a sessão após envio bem-sucedido, movendo o envio para fora da transação). Adicionar índice único parcial (customer_phone, unit_id) WHERE status='PENDING' em nova migration para eliminar a corrida.

#### ✅ RESOLVIDO · P2 · whatsapp_access_token e whatsapp_app_secret armazenados em texto plano na tabela tenants

> ✅ **Já resolvido no PR #16** (`fix/encrypt-meta-credentials`) — confirmado neste lote: `Tenant.whatsappAccessToken`/`whatsappAppSecret` usam `@Convert(EncryptedStringConverter.class)` (AES-256-GCM, chave `ENCRYPTION_KEY`); o `TenantResponse` expõe só um booleano "configurado?", nunca o valor. Este achado estava sem marca no relatório.

`src/main/resources/db/migration/V34__add_whatsapp_config_to_tenants.sql:3` · _Segurança/Multi-tenant_

- **Problema:** As credenciais Meta por tenant (whatsapp_access_token TEXT, whatsapp_app_secret VARCHAR) são gravadas em texto plano, destoando do padrão do projeto para segredos (refresh tokens são hash SHA-256). O access token permite enviar mensagens e administrar Flows pela WABA do tenant; o app_secret permite forjar assinaturas HMAC do webhook. Um dump/backup do banco ou um SELECT via qualquer vazamento expõe as credenciais de todas as operadoras de uma vez — raio de dano cross-tenant.
- **Cenário de falha:** Backup do Postgres vaza (ou leitura indevida da tabela tenants) → atacante obtém access tokens de todas as WABAs e app_secrets → envia mensagens em nome de todas as operadoras e forja webhooks HMAC-válidos para injetar cotações.
- **Correção:** Cifrar as colunas em nível de aplicação (AES-GCM com chave em variável de ambiente, via AttributeConverter JPA) — hash não serve pois o token precisa ser usado. Garantir também que esses campos nunca sejam serializados em DTOs de resposta do tenant.

#### ✅ RESOLVIDO · P2 · @Modifying (anotação de repositório Spring Data) aplicada a método de service — no-op enganoso

> ✅ **Resolvido em `fix/dead-code-noop-batch-p2`** (PR #34, 2026-07-10) — removida a anotação `@Modifying` (e seu import) de `expireOldSessions`, mantendo apenas `@Scheduled` + `@Transactional`.

`whatsapp/application/service/WhatsAppFlowSessionService.java:107` · _Qualidade/Arquitetura_

- **Problema:** expireOldSessions está anotado com org.springframework.data.jpa.repository.@Modifying, que só tem efeito em métodos de interface de repositório (o lugar correto já a usa: WhatsAppFlowSessionRepository.expirePendingSessions:21). No service é código morto que sugere semântica inexistente e confunde manutenção futura.
- **Cenário de falha:** Sem falha em runtime — a anotação é ignorada; o risco é de manutenção (leitor assume comportamento de clear/flush automático que não ocorre).
- **Correção:** Remover a anotação @Modifying (e o import correspondente na linha 12) do service, mantendo apenas @Scheduled + @Transactional.
