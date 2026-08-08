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

## ✅ Fase 0 — Gates de isolamento (backend puro) — **CONCLUÍDA** (2026-08-08)

Repo: **`star-protecao-api`** · Não toca em nada do painel.

| # | Etapa | Skill | Status |
|---|---|---|---|
| 0.1 | Remover `findBySlugAndActive`; confirmar `findBySlugAndTenantId` | ✅ `star-jpa-repository` | ✅ feito |
| 0.2 | Reescrever os 3 endpoints públicos escopados por tenant | ⚠️ `star-rest-controller` **com o desvio acima** | ✅ feito |
| 0.3 | Validação unit↔tenant no service | ❌ sem skill — manual | ✅ feito |
| 0.4 | Handler `IncorrectResultSizeDataAccessException` | ❌ sem skill — manual | ✅ feito |
| 0.5 | Rate limit em memória em `/api/v1/public/**` | ❌ sem skill — filtro servlet manual | ✅ feito |
| 0.6 | `e2e/06-public-funnel.spec.ts` (5 casos) | ❌ sem skill — Playwright | ⚠️ escrito, **não executado** |
| 0.7 | **Auditoria do diff** | ✅ `star-multitenant-review` | ✅ **aprovar** |

**Ordem obrigatória:** 0.1 → 0.2/0.3 → 0.4 → 0.5 → 0.6 → 0.7.

### O que ficou diferente do previsto

- **`findBySlugAndTenantId` não serviu** para o G1: ele não filtra `active`, e o caso 4 do teste de
  isolamento exige 404 para filial desativada. Entraram dois `@Query` com `JOIN FETCH` filtrando
  `unit.active` **e** `tenant.active` na cláusula WHERE — `findActiveBySlugAndActiveTenant` e
  `findActiveByIdAndActiveTenant`. De quebra isso resolve o item "checar `tenant.active`", que o
  design listava à parte.
- **`findByIdAndActive(UUID, boolean)` também foi removido** do `UnitRepository` (o plano só pedia o
  por slug). Ficaria órfão e é o mesmo footgun: resolve unidade sem conhecer tenant.
- **O rate limit escopa `/api/v1/public/tenants/`, não `/api/v1/public/**`.** Desvio deliberado: o
  webhook e o exchange de Flows (`/api/v1/public/whatsapp/**`) são chamados pela Meta com retry, e um
  429 ali derruba mensagem de cliente. Custo aceito: endpoint público novo fora do prefixo `tenants/`
  nasce sem freio.
- **`EmptyResultDataAccessException` ganhou handler próprio (404)** além do
  `IncorrectResultSizeDataAccessException` (409). Ele é *subclasse* do outro — sem o handler
  específico, todo "não encontrado" do Spring Data viraria 409. É mudança de comportamento
  repo-wide, não só do funil.
- **Quatro specs E2E usavam a rota pública antiga** (`01`, `03`, `04`, `05`) e foram atualizados. O
  `06` trava a regressão com uma asserção de que `/api/v1/public/units/slug/{slug}` não existe mais.
- **Sem migration** — a fase não mexe em schema. A próxima livre continua sendo a V48.

### Pendência que impede declarar o critério de aceite

Os 5 casos de `e2e/06-public-funnel.spec.ts` **não foram executados**: `E2E_OWNER_EMAIL` está vazio no
`.env` e o Playwright não está instalado. O que substitui parcialmente:
`PublicFunnelRateLimitWiringTest` (`@SpringBootTest` + MockMvc) prova que o filtro está na chain, casa
com a rota real e consome o balde uma única vez por requisição — a dupla registração
(`@Component` + `addFilterBefore`) era a hipótese que o teste unitário não conseguia falsificar.

Nova forma dos endpoints (do design, G1):

```
GET  /api/v1/public/tenants/{tenantId}/units/slug/{unitSlug}
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/vehicles/lookup
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/quotations
```

---

## Fase 1 — Landing + vertical `Lead`

### ✅ 1A · Backend (`star-protecao-api`) — **CONCLUÍDA** (2026-08-08)

| # | Etapa | Skill | Status |
|---|---|---|---|
| 1.1 | Vertical `Lead` inteira | ✅ `star-module-scaffold` | ✅ feito |
| — | ↳ entidade + `LeadStatus` + **migration V48** + teste | ↳ `star-jpa-entity` | ✅ |
| — | ↳ `LeadRepository` (`JpaSpecificationExecutor`, sem finder por id cru) | ↳ `star-jpa-repository` | ✅ |
| — | ↳ `updateStatus` + `LeadStatusChangedEvent` | ↳ `star-status-transition-service` | ✅ |
| — | ↳ DTOs + `LeadService` | ↳ inline | ✅ |
| — | ↳ endpoints do painel (**com** `validateUnitAccess` + `@PreAuthorize`) | ↳ `star-rest-controller` | ✅ |
| 1.2 | `metaPixelId` / `gaMeasurementId` no `Tenant` + **migration V49** | ✅ `star-jpa-entity` | ✅ feito |
| 1.3 | `LandingResponse` (DTO público curado) | ❌ manual | ✅ feito |
| 1.4 | Honrar `saveAsLead` no `PublicQuotationService` | ❌ manual | ✅ feito |
| 1.5 | Auditoria do diff | ✅ `star-multitenant-review` | ✅ **aprovar** |

#### O que ficou diferente do previsto

- **Não há POST de lead no painel.** O plano listava `create` entre as operações da 1.1, mas lead nasce
  da landing — um endpoint de criação abriria um caminho paralelo ao funil, com outras regras. As
  operações são `list`, `getById`, `updateStatus`.
- **`seller` é nulável no `Lead`.** `RoundRobinService.assignNextSeller` lança quando a unidade não tem
  vendedor ativo na fila, e perder o contato por isso derrota a captura.
- **O contrato do passo 3 mudou:** `POST …/quotations` passou a devolver `PublicFunnelResponse`
  (`outcome: COTACAO | LEAD`) em vez de `QuotationResponse`. O passo tem duas saídas legítimas e quem
  decide qual é o lookup, no servidor — dois endpoints obrigariam o front a saber de antemão.
- **`UnitPublicResponse` foi deletado**, substituído pelo `LandingResponse`. A resposta do passo 1
  agora é aninhada (`unit` / `tenant` / `analytics`); quatro specs E2E foram ajustados.
- **A migration V48 precisou da coluna `version`** — `BaseEntity` tem `@Version` NOT NULL (as tabelas
  antigas a receberam na V38). Sem ela, `ddl-auto=validate` derruba o boot.
- **Bug encontrado e corrigido na auditoria:** o fallback "unidade sem vendedor" não funcionava.
  O código capturava `EntityNotFoundException` de `assignNextSeller`, mas esse método é
  `@Transactional` e **participa da mesma transação** — quando um método participante lança, o
  interceptador marca a transação como `rollback-only`. O `catch` parecia funcionar e o commit
  estouraria com `UnexpectedRollbackException`: 500 e contato perdido, exatamente o que a feature
  existe para evitar. Trocado por uma consulta prévia à fila
  (`findActiveInRoundRobinOrder(unitId).isEmpty()`), que evita a exceção em vez de tentar absorvê-la.

#### Consequências aceitas (achados 🟡 da auditoria)

- **A superfície de escrita pública cresceu.** Antes, lookup falho devolvia 400 e não gravava nada;
  agora grava. Dentro do rate limit (5/10min por IP, 60/h por unidade — efetivo 2× nas duas máquinas),
  um anônimo consegue criar ~120 leads-lixo por hora por unidade. É a premissa da feature, mas o
  número foi calibrado para cotações, não para "todo lookup falho persiste" — revisar com tráfego real.
- **Lead-lixo consome rodada do round-robin.** `assignNextSeller` incrementa `assignmentCount`, mexe em
  `lastAssignmentAt` e rotaciona `roundRobinPosition`. Não é problema de isolamento (é a própria
  unidade do tenant), mas distorce a métrica de distribuição por vendedor.

#### Pendência

`e2e/07-leads.spec.ts` foi escrito (captura, máquina de estados, `DESCARTADO` sem motivo, ausência de
POST) mas **não executado** — mesma limitação da Fase 0: sem credenciais `E2E_OWNER_*` e sem Playwright
instalado.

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

### ✅ 1B · Frontend — vertical `Lead` no painel (`star-protecao-admin`) — **CONCLUÍDA** (2026-08-08)

**Recomendação: usar a orquestradora.** A `star-web-feature-scaffold` encadeia na ordem correta e
valida `bun run build` + `bun run test` entre etapas.

| # | Etapa | Skill | Status |
|---|---|---|---|
| 1.6 | Vertical `Lead` no painel | ✅ `star-web-feature-scaffold` | ✅ feito |
| — | ↳ tipo + `leadsApi` + `queryKeys.leads` | ↳ `star-web-data-contract` | ✅ |
| — | ↳ `hooks/use-leads.ts` (+ `useUpdateLeadStatus`) | ↳ `star-web-query-hooks` | ✅ |
| — | ↳ `change-lead-status-dialog.tsx` + `STATUS_STYLES` | ↳ `star-web-status-dialog` | ✅ |
| — | ↳ rota de lista + registro no `router.tsx` | ↳ `star-web-list-route` | ✅ |
| — | ↳ rota de detalhe + registro no `router.tsx` | ↳ `star-web-detail-route` | ✅ |

Gates: `bun run build` verde entre cada etapa; `bun run test` **159 testes** verdes (12 novos).

#### O que ficou diferente do previsto

- **`lookupError` é enum, não string.** O `LeadResponse` traz `VehicleLookupError`
  (`NOT_FOUND`/`BLACKLISTED`/`OVER_LIMIT`/`API_ERROR`/`FIPE_NOT_FOUND`). Entrou como union em
  `types.ts` + um mapa de rótulos pt-BR (`components/leads/lead-labels.ts`), compartilhado por lista
  e detalhe. Sem ele a coluna "Motivo" mostraria o valor cru do enum.
- **A degradação de `vehicle` é pelo objeto, não pelo código de erro.** O `LeadService.toResponse`
  monta o `VehicleSummary` só quando `lead.getBrand() != null` — ou seja, `FIPE_NOT_FOUND` também
  pode chegar sem veículo. A UI testa `lead.vehicle`, nunca o `lookupError`, para decidir o fallback.
  `fipeValue` é nulável **dentro** do sumário (`BigDecimal` sem `nullable = false`).
- **Entrada no menu lateral não estava no plano** — e sem ela a rota é inalcançável (nenhuma tela
  linka para leads). Adicionada em `app-sidebar-nav.ts` sob "Cotações": "Leads" para
  OWNER/ADMIN/MANAGER e "Meus Leads" para SELLER (o `LeadService.list` já o escopa aos leads dele).
- **O diálogo usa Zod `safeParse`**, enquanto os dois diálogos-modelo (`quotation`/`sinistro`) validam
  à mão. Segue a regra #5 do `CLAUDE.md` e, de quebra, trava o `@Size(max = 255)` do
  `UpdateLeadStatusRequest` no cliente — o modelo manual só checava vazio.
- **Sem `star-web-form-sheet` e sem delete**, como previsto: não há POST nem DELETE de lead.

#### Fora de escopo (deliberado)

Filtro por `sellerId` **não** foi exposto na UI. O endpoint aceita o param e o hook o repassa, mas a
tela só filtra por status — um seletor de vendedor pede a lista de vendedores da unidade e vale mais
quando houver volume real. Nada a mudar no contrato para ligá-lo depois.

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

### ✅ 1C · Frontend — a landing (código manual) — **CONCLUÍDA** (2026-08-08)

Nenhuma skill cobre. Seguir o `CLAUDE.md` do front diretamente.

| # | Etapa | Referência de padrão | Status |
|---|---|---|---|
| 1.7 | Rota `routes/publico/cotar.$unitSlug.tsx` + registro no `router.tsx` como filho **direto** do `rootRoute` | `star-web-list-route` como referência de *registro* de rota, nunca de conteúdo | ✅ |
| 1.8 | Formulário de 3 passos | Regra #5 do CLAUDE.md: `useState` + Zod `safeParse` no submit, erros manuais por campo. **Não** react-hook-form | ✅ |
| 1.9 | `lib/brand-theme.ts` — paleta OKLCH derivada de `primaryColor` | tokens de `index.css` | ✅ |
| 1.10 | Code-splitting da árvore autenticada | — | ✅ |
| 1.11 | Banner de consentimento + gate do pixel | — | ✅ |
| 1.12 | Regra ESLint `no-restricted-imports` no diretório da landing | impede import de `_authenticated`/`accounts.ts` | ✅ |

**Passo crítico herdado das skills de rota:** sem editar `src/router.tsx`, a rota dá **404 silencioso**.
Vale para a landing igual às rotas do painel.

Gates: `bun run build` verde, `bun run test` **202 testes** (43 novos), `bun run lint` sem problema novo
(as 28 ocorrências pré-existentes seguem iguais).

#### Arquivos

```
src/routes/publico/cotar.$unitSlug.tsx          rota pública (filha direta do rootRoute)
src/star_protecao_web/lib/public-api.ts         fetch SEM JWT + tipos dos DTOs públicos
src/star_protecao_web/lib/brand-theme.ts        hex → rampa OKLCH
src/star_protecao_web/components/landing/       seções, formulário, consentimento, pixel
src/__tests__/router-registration.test.ts       trava o "esqueci de registrar = 404 silencioso"
```

#### O que ficou diferente do previsto

- **O code-splitting exigiu dividir 26 arquivos de rota, não configurar o bundler.** A árvore de rotas
  precisa existir de forma síncrona (o `createRouter` a monta inteira), mas os **componentes** não —
  `lazyRouteComponent` resolve isso e **exige o componente em outro módulo**. Cada rota autenticada
  virou `X.tsx` (definição, ~8 linhas) + `X.page.tsx` (componente). Entraram junto o shell
  (`_authenticated`) e o `login`, que também são peso morto para o visitante anônimo.
  Resultado: chunk de entrada **1.273 kB → 516 kB** (gzip 380 → 159 kB), com 26 chunks sob demanda.
  Critério de aceite verificado por grep no bundle: strings do painel ausentes, strings da landing
  presentes.
- **`clientCategory` é obrigatório no lookup e opcional na cotação.** `VehicleLookupRequest` marca
  `@NotNull`; `PublicQuotationRequest` não. O formulário manda sempre (default marcado), então a
  diferença não aparece — mas quem mexer no passo 1 precisa saber que ali não é opcional.
- **O 400 do `BLACKLISTED` também é tratado no envio final**, não só no lookup. A blacklist pode mudar
  entre os dois passos, e o `PublicQuotationService` recomputa tudo — sem esse `catch`, o visitante
  veria um erro cru depois de preencher o formulário inteiro.
- **Validação de placa no cliente**, espelhando o `PlacaValidator`. Não é duplicação de regra por
  capricho: cada lookup dispara **duas APIs pagas**, e placa malformada é recusa garantida no servidor.
- **`getTenantLookup()` é reusado do `tenant-resolver.ts`**, não reescrito. É o módulo que já sabe a
  diferença entre `{slug}.localhost` (dev) e `app.{custom_domain}` (produção); uma segunda cópia
  divergiria, e a divergência só apareceria em produção.
- **A regra do ESLint libera `import type`** de `star_protecao/types.ts` (`allowTypeImports`) e proíbe
  o resto. Tipos somem no build; manter o espelho dos DTOs num lugar só evita divergência. Runtime
  (`accounts`, `api`, `hooks/*`, layouts) é bloqueado — verificado com um arquivo-sonda.
- **Devtools do router saíram do caminho do visitante anônimo** (`import.meta.env.DEV` + `lazy`). Não
  mudou o tamanho medido (já eram no-op em produção), mas o import estático no `__root` era uma
  armadilha esperando uma versão nova do pacote.

#### Pendências antes do primeiro cliente no ar

- **Não exercitado contra o backend.** O Vite serve a rota (HTTP 200) e o módulo compila, mas a API não
  estava rodando nesta sessão — o funil completo (lookup → cotação/lead) só foi validado com os testes
  de `QuoteForm`, contra o transporte mocado.
- **Domínio próprio não foi testado.** Dev resolve o tenant por **slug**; produção, por
  `custom_domain`. São ramos diferentes do mesmo `getTenantLookup()` — **o que funciona local não prova
  que o domínio próprio funciona.** Testar em staging com domínio real (critério de aceite da Fase 1).
- **Texto jurídico do consentimento é placeholder.** O mecanismo está pronto e testado (nada carrega
  antes do aceite); a redação dos dois aceites — cookies e dado pessoal — continua em aberto no design.

---

## ✅ Fase 2 — Observabilidade e qualidade do funil — **BACKEND CONCLUÍDO** (2026-08-08)

Repo: **`star-protecao-api`** (+ pequena parte no front).

| # | Etapa | Skill | Status |
|---|---|---|---|
| 2.1 | `source` + UTM na `Quotation` e no `Lead` + **migration V50** | ✅ `star-jpa-entity` | ✅ feito |
| 2.2 | Criar e **publicar** `QuotationCreatedEvent` | ❌ manual | ✅ feito |
| 2.3 | Método novo no `NotificationService` | ❌ manual | ✅ feito |
| 2.4 | Listener de notificação ao vendedor | ✅ `star-event-listener` modo **`async`** | ✅ feito |
| 2.5 | `phone` / `email` na `Unit` + **migration V51** | ✅ `star-jpa-entity` | ✅ feito |
| 2.6 | Placeholder de e-mail → `.invalid` | ❌ manual | ✅ feito |
| 2.7 | Alerta "unidade sem regra de preço" | ❌ manual | ⚠️ **backend feito; UI é do repo do front** |
| 2.8 | Auditoria do diff | ✅ `star-multitenant-review` | ✅ **aprovar** |

### O que ficou diferente do previsto

- **`TrafficOrigin` em vez de um campo no DTO.** A origem vem do **ponto de entrada**, nunca do corpo:
  se `source` entrasse no payload, um vendedor poderia carimbar a cotação manual dele como
  `LANDING_PUBLICA` e inflar o resultado da campanha — e o campo existe justamente para dizer a verdade
  sobre o funil. `QuotationService.create` ganhou um parâmetro; as três chamadas usam fábrica fixa
  (`manual()` no painel, `landing()` no funil, `whatsappFlow()` no Flow). Os **UTM** são o oposto: só o
  navegador conhece a query string do anúncio, então vêm do corpo — limitados a
  `@Size(max = 100)` porque o endpoint é anônimo.
- **`LeadCapturedEvent` entrou junto do `QuotationCreatedEvent`** (extensão deliberada). O plano previa
  notificar só na criação de cotação, porque a entidade `Lead` não existia quando ele foi escrito. Mas o
  lead é o caso em que o vendedor **mais** precisa do aviso: não há cotação no funil, e a landing
  prometeu ao visitante que alguém entraria em contato. Notificar só a cotação cumpriria o item pela
  metade. O listener trata os dois, com frases diferentes — a ação do vendedor não é a mesma.
- **`sellerId` é nulável no `LeadCapturedEvent`.** Unidade sem fila de round-robin captura o lead mesmo
  assim; sem vendedor não há a quem notificar, e o listener retorna cedo.
- **As preferências do vendedor passaram a ser honradas.** `Seller.notifyEmail`/`notifyWhatsapp` existem
  na entidade e **nada as consultava** até agora.
- **2.7 é meio-item aqui.** O backend expõe `hasPricingRules` no `UnitResponse`, vindo de uma query por
  tenant (`findUnitIdsWithActiveRules`) e não de um `exists` por linha — seria N+1 na tela de unidades.
  O alerta visual é do `star-protecao-admin`.
- **`phone`/`email` da `Unit` já saem resolvidos no `LandingResponse`** (unidade quando preenchida, senão
  o tenant). O fallback é do servidor: se fosse do front, cada tela que exibisse contato precisaria
  lembrar da regra, e uma delas esqueceria.

### Ressalvas da auditoria

- **`ADD CONSTRAINT ... CHECK` na V50 valida sob `ACCESS EXCLUSIVE`.** Irrelevante na escala atual
  (milhares de linhas). Quando `quotations` crescer, o padrão seguro é `NOT VALID` +
  `VALIDATE CONSTRAINT`, que troca o bloqueio total por um lock fraco.
- **UTM são strings não confiáveis persistidas**, devolvidas ao painel no `OriginSummary`. React escapa
  e o template de e-mail usa `th:text` (e nem os inclui) — mas não podem ser interpolados em HTML no
  servidor no futuro.

### Pendências

- **Front:** alerta de "unidade sem regra de preço" na tela de unidades (consome `hasPricingRules`), e
  os campos novos (`phone`/`email` da unidade, `source`/UTM em cotações e leads) na UI.
- **Nenhum E2E novo foi executado** — mesma limitação das fases anteriores.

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

Aplicadas nesta branch: **V48** (`leads`), **V49** (pixels no `Tenant`), **V50** (`source`/UTM),
**V51** (`phone`/`email` na `Unit`). A próxima livre é a **V52** — mas **não reserve**: confira sempre
lendo o diretório, porque outra branch pode mergear antes. A `star-jpa-entity` detecta o próximo número
(`ls src/main/resources/db/migration | sort -V | tail -1`), não o `CLAUDE.md`.
