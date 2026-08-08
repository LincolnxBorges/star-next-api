# Landing de cotação pública — Plano de execução por skill

> **Data:** 2026-08-07 · **Status:** plano de execução, nada codado
>
> 📋 **Cópia sincronizada.** O original vive em
> `star-protecao-admin/docs/plans/2026-08-07-landing-plano-execucao-skills.md`. O módulo cruza os dois
> repositórios; a cópia existe para que uma sessão aberta no backend seja autossuficiente.
> **Editou aqui? Replique lá** — cópias divergentes são piores que cópia nenhuma.
>
> **Design:** [`2026-08-04-landing-cotacao-publica-design.md`](2026-08-04-landing-cotacao-publica-design.md)
> **Estado atual (as-is):** `star-protecao-admin/docs/funil-cotacao-publica.md` (outro repo)
>
> **Branch (nos dois repos):** `feat/landing-cotacao-publica`, criada a partir de `main`.
> ⚠️ O default branch dos dois repositórios é **`main`**, não `master`.

Este documento mapeia cada etapa do design para a **skill** que a gera, nos dois repositórios. Onde
nenhuma skill se aplica, isso está dito explicitamente — e é ali que mora o risco de o código sair
fora do padrão.

## Catálogo disponível

| Backend (`star-protecao-api/.claude/skills/`) | Frontend (`star-protecao-admin/.claude/skills/`) |
|---|---|
| `star-jpa-entity` | `star-web-data-contract` |
| `star-jpa-repository` | `star-web-query-hooks` |
| `star-rest-controller` | `star-web-form-sheet` |
| `star-status-transition-service` | `star-web-status-dialog` |
| `star-event-listener` | `star-web-list-route` |
| `star-module-scaffold` *(orquestradora)* | `star-web-detail-route` |
| `star-multitenant-review` *(auditoria)* | `star-web-feature-scaffold` *(orquestradora)* |

---

## ⚠️ Duas incompatibilidades entre as skills e este módulo

Precisam ser conhecidas **antes** de invocar as skills, senão produzem código errado ou retrabalho.

### 1. `star-rest-controller` não serve para o controller público sem desvio explícito

A skill trata como **inviolável**:

- `@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/<recurso>")`
- **primeira linha de todo handler**: `tenantAccessValidator.validateAccess(tenantId)`
- `@PreAuthorize` por role em todo endpoint

O `PublicController` **não tem nenhuma das três**: é `permitAll` no `SecurityConfig:65`, não há usuário
autenticado, e o `tenantId` do path é o discriminador resolvido pelo host — não há JWT contra o qual
validar.

**Como proceder:** usar a skill pelo que ela acerta (controller fino, DTO record + `@Valid`, Swagger
`@Tag`/`@Operation`, teste `@WebMvcTest`) e **sobrescrever conscientemente** os três pontos acima.
Documentar o desvio em Javadoc no próprio controller — o padrão do projeto é explicar o porquê no
código, como já fazem `SecurityConfig` e `TenantCorsOriginRegistry`.

> **Consequência prática:** o `star-multitenant-review` **vai apontar** o controller público como
> violação crítica ("handler namespaced sem `validateAccess`"). Isso é esperado, não é bug do revisor.
> O achado deve ser resolvido como **exceção documentada**, nunca "corrigido" adicionando
> `validateAccess` — isso quebraria o funil, porque não há JWT.

### 2. Nenhuma skill do front cobre rota pública

Todas as sete assumem escopo autenticado: `useUnitId()`/`useUnitSlug()` do `_unitLayout`, `tenantId` de
`getCurrentTenantId()`, `apiFetch` com `Authorization: Bearer`. Um grep por "público/sem auth" nas
skills do front não retorna nada.

**A landing em si é código manual**, seguindo o `CLAUDE.md` do front diretamente (form com `useState` +
Zod `safeParse`, primitivos de `components/ui/`, labels pt-BR). As skills do front **valem para a
vertical `Lead` no painel**, que é uma feature convencional.

---

## Fase 0 — Gates de isolamento (backend puro)

Repo: **`star-protecao-api`** · Não toca em nada do painel.

| # | Etapa | Skill | Inputs a fornecer |
|---|---|---|---|
| 0.1 | Remover `findBySlugAndActive`; confirmar `findBySlugAndTenantId` | ✅ `star-jpa-repository` | módulo `account`, entidade `Unit`, finders escopados desejados |
| 0.2 | Reescrever os 3 endpoints públicos escopados por tenant | ⚠️ `star-rest-controller` **com o desvio acima** | módulo `shared`, métodos do `PublicQuotationService`, verbos + rotas, **sem roles** |
| 0.3 | Validação unit↔tenant no service | ❌ sem skill — manual | — |
| 0.4 | Handler `IncorrectResultSizeDataAccessException` | ❌ sem skill — manual, seguindo o padrão do `GlobalExceptionHandler` | — |
| 0.5 | Rate limit em memória em `/api/v1/public/**` | ❌ sem skill — filtro servlet manual | — |
| 0.6 | `e2e/06-public-funnel.spec.ts` (5 casos) | ❌ sem skill — Playwright, seguir `e2e/helpers.ts` | — |
| 0.7 | **Auditoria do diff** | ✅ `star-multitenant-review` | base ref `main` |

**Ordem obrigatória:** 0.1 → 0.2/0.3 → 0.4 → 0.5 → 0.6 → 0.7.
A 0.7 fecha a fase e é onde a exceção documentada do item 1 acima aparece.

Nova forma dos endpoints (do design, G1):

```
GET  /api/v1/public/tenants/{tenantId}/units/slug/{unitSlug}
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/vehicles/lookup
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/quotations
```

---

## Fase 1 — Landing + vertical `Lead`

### 1A · Backend (`star-protecao-api`)

**Recomendação: usar a orquestradora.** A `star-module-scaffold` encadeia entidade → repository → DTOs
→ service → controller numa invocação, e gera inline as camadas sem skill própria (DTOs, service CRUD).
É preferível a invocar quatro skills em sequência.

| # | Etapa | Skill | Inputs a fornecer |
|---|---|---|---|
| 1.1 | Vertical `Lead` inteira | ✅ `star-module-scaffold` | módulo (`quotation`), entidade `Lead` + atributos, **tem status: SIM** (ver máquina de estados abaixo), operações (`create`, `list`, `getById`, `updateStatus`), roles, escopo tenant+unit |
| — | ↳ entidade + `LeadStatus` + migration + teste | ↳ `star-jpa-entity` | delegado |
| — | ↳ `LeadRepository` com finders escopados | ↳ `star-jpa-repository` | delegado |
| — | ↳ **`updateStatus` + `LeadStatusChangedEvent`** | ↳ `star-status-transition-service` | delegado |
| — | ↳ DTOs + `LeadService` | ↳ gerado inline pela orquestradora | — |
| — | ↳ endpoints do painel | ↳ `star-rest-controller` (**aqui com** `validateAccess` + `@PreAuthorize`) | delegado |
| 1.2 | Campos `metaPixelId` / `gaMeasurementId` no `Tenant` + migration | ✅ `star-jpa-entity` (completar entidade existente) | módulo `account`, entidade `Tenant`, os 2 campos |
| 1.3 | `LandingResponse` (DTO público curado) | ❌ manual — allowlist campo a campo | — |
| 1.4 | Honrar `saveAsLead` no `PublicQuotationService` | ❌ manual | — |
| 1.5 | Auditoria do diff | ✅ `star-multitenant-review` | base ref `main` |

#### Máquina de estados do `Lead` — decidida

```
                    ┌──────────────┐
        ┌──────────►│ EM_CONTATO   │──────────┐
        │           └──────┬───────┘          │
   ┌────┴───┐              │                  ▼
   │  NOVO  │──────────────┼───────────►┌────────────┐
   └────┬───┘              │            │ CONVERTIDO │  (terminal)
        │                  │            └────────────┘
        │                  ▼
        └────────────►┌────────────┐
                      │ DESCARTADO │  (terminal, exige motivo)
                      └────────────┘
```

| De | Para |
|---|---|
| `NOVO` | `EM_CONTATO`, `CONVERTIDO`, `DESCARTADO` |
| `EM_CONTATO` | `CONVERTIDO`, `DESCARTADO` |
| `CONVERTIDO` | — (terminal) |
| `DESCARTADO` | — (terminal) |

**Por que `NOVO → CONVERTIDO` direto é permitido.** Vendedor que fecha no primeiro contato não deveria
ser obrigado a um clique intermediário. O custo é perder a taxa de contato como métrica derivada do
status — que é recuperável pelo histórico de auditoria, se um dia importar.

**`DESCARTADO` exige motivo.** Espelha `rejectionReason` da `Quotation`. É o campo condicional que a
`star-status-transition-service` aplica na transição e que a `star-web-status-dialog` renderiza no
`ACTION_CONFIG`.

**Escopo deliberado:** `CONVERTIDO` é um marcador manual do vendedor, **não** cria `Quotation` nem
vincula a uma. Ligar `Lead → Quotation` (FK nulável + fluxo "criar cotação a partir do lead") daria
conversão medida de verdade, mas é feature própria — fica para depois de o funil estar no ar.

**Auditoria:** a `star-status-transition-service` publica `LeadStatusChangedEvent`. Para registrar em
`audit_logs` é preciso um valor novo no enum `AuditEntityType` e o `star-event-listener` em modo
**`sync`** (padrão do `AuditLogListener`). Opcional na Fase 1; recomendado antes de escalar.

### 1B · Frontend — vertical `Lead` no painel (`star-protecao-admin`)

**Recomendação: usar a orquestradora.** A `star-web-feature-scaffold` encadeia na ordem correta e
valida `bun run build` + `bun run test` entre etapas.

| # | Etapa | Skill |
|---|---|---|
| 1.6 | Vertical `Lead` no painel | ✅ `star-web-feature-scaffold` |
| — | ↳ tipo + `leadsApi` + `queryKeys.leads` | ↳ `star-web-data-contract` |
| — | ↳ `hooks/use-leads.ts` (+ `useUpdateLeadStatus`) | ↳ `star-web-query-hooks` |
| — | ↳ `change-lead-status-dialog.tsx` + `STATUS_STYLES` | ↳ `star-web-status-dialog` |
| — | ↳ rota de lista + registro no `router.tsx` | ↳ `star-web-list-route` |
| — | ↳ rota de detalhe + registro no `router.tsx` | ↳ `star-web-detail-route` |

`star-web-form-sheet` **não se aplica**: lead não é criado à mão no painel — ele nasce da landing.
Informar isso à orquestradora para ela não gerar a etapa.

**Inputs da `star-web-status-dialog`** — um `ACTION_CONFIG` por status-alvo, espelhando a máquina de
estados do 1.1:

| Alvo | Label | Variant | Campo exigido |
|---|---|---|---|
| `EM_CONTATO` | "Marcar em contato" | default | — |
| `CONVERTIDO` | "Marcar convertido" | default | — |
| `DESCARTADO` | "Descartar" | destructive | **motivo** (obrigatório) |

E as entradas novas no `STATUS_STYLES` do `status-badge.tsx`: `NOVO`, `EM_CONTATO`, `CONVERTIDO`,
`DESCARTADO`. Quem valida a transição é o backend — o dialog só dispara.

### 1C · Frontend — a landing (código manual)

Nenhuma skill cobre. Seguir o `CLAUDE.md` do front diretamente.

| # | Etapa | Referência de padrão |
|---|---|---|
| 1.7 | Rota `routes/publico/cotar.$unitSlug.tsx` + registro no `router.tsx` como filho **direto** do `rootRoute` | `star-web-list-route` como referência de *registro* de rota, nunca de conteúdo |
| 1.8 | Formulário de 3 passos | Regra #5 do CLAUDE.md: `useState` + Zod `safeParse` no submit, erros manuais por campo. **Não** react-hook-form |
| 1.9 | `lib/brand-theme.ts` — paleta OKLCH derivada de `primaryColor` | tokens de `index.css` |
| 1.10 | Code-splitting da árvore autenticada | — |
| 1.11 | Banner de consentimento + gate do pixel | — |
| 1.12 | Regra ESLint `no-restricted-imports` no diretório da landing | impede import de `_authenticated`/`accounts.ts` |

**Passo crítico herdado das skills de rota:** sem editar `src/router.tsx`, a rota dá **404 silencioso**.
Vale para a landing igual às rotas do painel.

---

## Fase 2 — Observabilidade e qualidade do funil

Repo: **`star-protecao-api`** (+ pequena parte no front).

| # | Etapa | Skill | Nota de ordem |
|---|---|---|---|
| 2.1 | `source` + UTM na `Quotation` e no `Lead` + migration | ✅ `star-jpa-entity` | — |
| 2.2 | Criar e **publicar** `QuotationCreatedEvent` | ❌ manual | A `star-status-transition-service` cobre eventos de **transição de status**, não de criação |
| 2.3 | Método novo no `NotificationService` | ❌ manual | **Pré-requisito da 2.4** |
| 2.4 | Listener de notificação do lead ao vendedor | ✅ `star-event-listener` modo **`async`** | A skill **para e pede** se o evento (2.2) ou o método do `NotificationService` (2.3) não existirem. Respeitar a ordem |
| 2.5 | `phone` / `email` na `Unit` + migration | ✅ `star-jpa-entity` | — |
| 2.6 | Placeholder de e-mail → `.invalid` | ❌ manual, uma linha | — |
| 2.7 | Alerta "unidade sem regra de preço" no painel | ❌ manual | — |
| 2.8 | Auditoria do diff | ✅ `star-multitenant-review` | — |

---

## Fase 3 — Link pronto no painel

Repo: **`star-protecao-admin`**.

| # | Etapa | Skill |
|---|---|---|
| 3.1 | Link + copiar + QR + UTM em `routes/tenant/unidades.tsx` | ⚠️ `star-web-list-route` só como **referência de padrão** — é modificação de tela existente, não geração |
| 3.2 | Estado "ative seu domínio para liberar a página de cotação" | ❌ manual |

O helper `tenantHostname(slug, customDomain)` já monta o host — não escrever domínio à mão.

---

## Fase 4 — Automação de domínio/certificado

Nenhuma skill se aplica (cliente de API externa + job). Padrões a seguir no código existente:
`FinancialOverdueJob` (job agendado) e `TenantCorsOriginRegistry` (refresh periódico).
Adiável — até ~10 clientes o procedimento manual documentado ainda ganha.

---

## Cobertura das skills — onde está o risco

| Bloco | Cobertura |
|---|---|
| Vertical `Lead` (backend + painel) | ✅ **Alta** — duas orquestradoras cobrem quase tudo |
| Entidades, migrations, repositórios | ✅ **Alta** — `star-jpa-entity` detecta o próximo `V{N}` sozinho |
| Endpoints do painel | ✅ **Alta** |
| Endpoints públicos | ⚠️ **Parcial** — skill serve à estrutura, não ao RBAC |
| Notificação por evento | ✅ **Alta**, respeitada a ordem de pré-requisitos |
| **A landing em si** | ❌ **Nenhuma** |
| **Rate limit, code-splitting, brand-theme, consentimento, E2E** | ❌ **Nenhuma** |

Leitura: as skills cobrem bem o que é **convencional** (a vertical `Lead` é um CRUD como qualquer
outro). O que é **novo** — página pública, tema derivado, rate limit, consentimento — é manual e é onde
a revisão humana precisa se concentrar. A `star-multitenant-review` ao fim de cada fase de backend é o
contrapeso.

## Ordem de execução recomendada

1. **Fase 0 inteira** — backend puro, não toca no painel, entrega o gate de isolamento com teste.
2. **Fase 1A** → **1B** → **1C** — backend antes do front, porque o front espelha os DTOs.
3. **Fase 2**, **3**, **4** — incrementais, na ordem de valor.

**Não há mais decisão pendente bloqueando o início.** A máquina de estados do `Lead` está definida e é
entrada direta da `star-module-scaffold`.

## Migrations

A próxima livre é a **V48**. Fases 1 e 2 trazem várias — **numerar na ordem em que forem mergeadas**,
nunca reservar antecipadamente. A `star-jpa-entity` detecta o próximo número lendo o diretório
(`ls src/main/resources/db/migration | sort -V | tail -1`), não o `CLAUDE.md`.
