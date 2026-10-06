# Módulo de IA — Assistente guiado da operadora · Referência técnica completa

> **Público desta doc:** um agente de IA (ou dev) que vai **implementar o frontend** e derivar as estórias por fase.
> **Status do backend:** catálogo v1 completo (11 tools) + infra P1 (quota, histórico efêmero, eval). Na branch
> `feat/ai-assistant-module` / PR #49 — **ainda não mergeado**. Build verde. Fonte da verdade = **o código**;
> esta doc reflete o código em `src/main/java/.../ai/` na data de escrita.
> **Complementa:** `docs/2026-07-11-ai-assistant-module.md` (discovery/decisões de produto). Aqui é o **como funciona**.

---

## 1. O que é (em uma frase)

Uma **camada de linguagem natural** sobre os dados **já existentes e já isolados por tenant** da Star Next. Não é
"mais um chatbot": é um **assistente guiado** — mais um *command palette em linguagem natural* do que um ChatGPT.
Global no acesso, **estreito no escopo**: o que a IA oferece, faz e recusa é **exatamente** o catálogo de tools.

Dois princípios que moldam o frontend inteiro:

1. **Draft-and-confirm** — a IA **nunca commita** uma escrita. Ela **propõe** uma ação estruturada; o **humano
   confirma na UI que já existe** (o mesmo dialog/form dos fluxos manuais). A escrita real passa pelo endpoint REST
   validado de sempre. Alucinação de parâmetro, no pior caso, vira um formulário errado que o humano corrige — nunca
   dado gravado errado.
2. **O catálogo é a fonte única da verdade** — uma lista de tools define, ao mesmo tempo: o que a IA **pode fazer**,
   o que ela **oferece** (chips de sugestão) e o que ela **recusa** (fora do catálogo → não existe). O front filtra
   os chips pelo mesmo RBAC que gateia a tool: ninguém vê atalho que tomaria 403.

---

## 2. Arquitetura de ponta a ponta

```
┌─────────┐   POST /ai/chat (SSE)    ┌──────────────────┐
│ Frontend │ ───────────────────────▶ │ AiChatController │  valida tenant do path vs JWT
│  (chat)  │   {message,convId?}      └────────┬─────────┘  captura+congela o AiRequestScope
│          │ ◀───────────────────────          │            (tenantId/unitId/role/sellerId do JWT, NUNCA do corpo)
└─────────┘   SSE: token/tool/done              ▼
                                     ┌──────────────────────┐
                                     │ SpringAiAssistantRuntime │  carrega histórico efêmero (convId)
                                     │  (Spring AI ChatClient)  │  monta prompt: system + histórico + msg
                                     └───────────┬──────────┘  streaming token-a-token
                                                 │ o modelo (Claude) decide chamar tools
                                                 ▼
                                     ┌──────────────────────┐
                                     │   ToolGateway (choke)  │  catálogo→RBAC→escopo→quota→
                                     │  único ponto de passagem │  desser.estrita→exec c/ timeout→
                                     └───────────┬──────────┘  truncamento→AUDITORIA síncrona→fail-closed
                                                 ▼
                                     ┌──────────────────────┐
                                     │  Tool (READ ou DRAFT) │  reusa os MESMOS services/repos
                                     │  escopada por Effective │  dos controllers → herda isolamento
                                     │  Scope (nunca do modelo)│  multi-tenant + RBAC + auditoria
                                     └──────────────────────┘
```

**Ponto-chave de segurança:** o escopo (`tenantId`, `unitId`, `role`, `sellerId`) é capturado **na thread do
request** a partir do **JWT** e **congelado** num `AiRequestScope` imutável, passado explícito às tools via
`ToolContext` (nunca ThreadLocal — quebra em streaming). **O modelo só preenche parâmetros de negócio**
(período, id, status). Ele **jamais** preenche identidade/escopo.

Arquivos: `ai/api/AiChatController.java`, `ai/application/AiScopeFactory.java`,
`ai/infrastructure/SpringAiAssistantRuntime.java`, `ai/application/ToolGateway.java`, `ai/application/tool/*`.

---

## 3. Contrato da API — o que o front consome HOJE

### Endpoint

```
POST /api/v1/tenants/{tenantId}/units/{unitId}/ai/chat
Accept: text/event-stream
Authorization: Bearer <JWT>            (obrigatório; @PreAuthorize OWNER/ADMIN/MANAGER/SELLER)
Content-Type: application/json

{
  "message": "como está meu funil essa semana?",   // obrigatório, @Size max 2000
  "conversationId": "c-8f3a...".                    // opcional, opaco, @Size max 64 (ver §8)
}
```

- **`tenantId`/`unitId` do path são validados contra o JWT** (`tenantAccessValidator.validateAccess`). O front
  usa a unidade ativa do usuário. Visão tenant-wide (todas as unidades) **não existe na v1** — sempre unit-scoped.
- **Gate por feature flag:** o controller só existe se o backend tiver `ANTHROPIC_API_KEY` configurada
  (`@ConditionalOnExpression`). **Sem chave → o endpoint responde 404.** Para saber disso sem chamar o modelo,
  use o `/ai/capabilities` abaixo.

### Disponibilidade e catálogo do usuário — `GET .../ai/capabilities`

```
GET /api/v1/tenants/{tenantId}/units/{unitId}/ai/capabilities
Authorization: Bearer <JWT>            (@PreAuthorize OWNER/ADMIN/MANAGER/SELLER — o mesmo do /chat)

200 { "enabled": true,  "tools": ["resumo_do_funil", "oportunidades", ...] }
200 { "enabled": false, "tools": [] }       // backend sem ANTHROPIC_API_KEY
```

- **Existe sempre** (não é condicional à chave) e **não invoca o modelo nem gasta quota**.
- `enabled` = o `/chat` existe neste ambiente (mesma condição: o bean `AssistantRuntime`).
- `tools` = o catálogo **já filtrado pelo papel/escopo do JWT** com os mesmos predicados do `ToolGateway`, na ordem do
  catálogo. Tool que aparece aqui nunca toma DENIED por papel/escopo (a quota é outra coisa — §9). É a fonte para os
  chips do front e substitui o espelho manual `ai-catalog.ts`.
- Mesma validação do chat: tenant do path vs. JWT e acesso à unidade → **403**; PLATFORM_ADMIN → **403**.

### Resposta — Server-Sent Events (streaming)

O corpo é um stream SSE de **eventos nomeados** (campo `event:`). Cinco tipos; **todo `data:` é JSON** — o front
sempre faz `JSON.parse(data)` e **roteia pelo `event:`**:

```
event: token
data: "Seu funil "

event: token
data: "essa semana: **12 cotações**"

event: tool
data: {"tool":"resumo_do_funil","nature":"READ","payload":{"period":"semana","total":12,"byStatus":{"PENDING":5}}}

event: done
data: {"conversationId":"c-8f3a..."}
```

| `event:` | `data:` | O que o front faz |
|---|---|---|
| `token` | **string JSON** — um chunk de narração em markdown | `JSON.parse` e **concatena** (render incremental) |
| `tool` | `{tool, nature, payload}` | `registry[tool].render(payload, nature)` — card (READ) ou CTA de confirmação (DRAFT) |
| `notice` | `{code}` — `QUOTA_EXCEEDED` | mostra um **banner** fora da narração; **não** encerra o turno |
| `done` | `{conversationId}` | fixa a conversa (multi-turn) e encerra o turno |
| `error` | `{code}` — `ROUND_LIMIT` \| `TIMEOUT` \| `INTERNAL` | encerra o turno com aviso; mantém o que já chegou (tokens/cards) |

- **Todo turno termina com exatamente um evento terminal: `done` OU `error`.** Fim do stream sem nenhum dos dois
  = a conexão caiu (rede) — trate como `INTERNAL`.
- **`error` só carrega o código**, nunca a mensagem da exceção. O texto é do front:
  `ROUND_LIMIT` → "a pergunta pediu ações demais; tente algo mais específico"; `TIMEOUT` → "demorou demais;
  tente uma pergunta mais estreita"; `INTERNAL` → "algo deu errado; tente de novo". O HTTP continua 200 (o
  stream já tinha começado) — **não** espere um corpo JSON de erro depois dos frames.

- **`token` é JSON-encodado** porque um chunk pode conter `\n` (markdown/listas); sem encode a quebra de linha
  quebraria o framing do SSE. **Nunca use `data` cru.**
- **`payload` é o result da tool verbatim** — os shapes de §6, sem re-encode. Se `payload.truncated === true`,
  o gateway cortou um resultado grande: mostre "refine o pedido", não um card quebrado.
- **Um único tipo `tool`** (não `tool_result`/`draft`/`navigate` separados): o front tem um registry
  `tool → renderer`, então tool nova **não** exige tipo de evento novo.
- **Recusas não viram `event: tool`.** `DENIED`/`ERROR` (quota, timeout, sem permissão) o **modelo narra** em
  texto — mantém a UX guiada.
- **`notice` é aviso, não fim.** Hoje só sai com `QUOTA_EXCEEDED`: a quota do tenant estourou e as tools estão
  recusadas até a janela andar. O modelo **também** narra a recusa — o banner complementa o texto e o turno segue
  até o `done`. Sai **no máximo uma vez por código por turno** (três tools barradas = um banner). Só carrega o
  código; o texto é do front (ex.: "o limite de uso do assistente foi atingido; tente mais tarde"). Código
  desconhecido: ignore (código novo não muda o tipo de evento).
- **Timeout do SSE:** 300s de duração **total** do turno (`SSE_TIMEOUT_MS`; 5 rodadas × 30s de tool + chamadas ao
  modelo). Ao estourar, chega `event: error` com `TIMEOUT`.
- **Cancelamento:** se o cliente desconecta, o backend descarta a subscription (para o loop de tools e o custo).
  O front deve fechar o stream ao trocar de pergunta ou sair da tela.
- **O `EventSource` nativo não serve** (só GET; este endpoint é POST + corpo). Leia o corpo como stream
  (`fetch` + `ReadableStream`/`TextDecoder`) e parseie os frames SSE à mão, olhando o campo `event:`.
- Erros **antes** do stream começar (403 de tenant/unidade, 400 de validação) continuam sendo HTTP normal com o
  `ErrorResponse` JSON da casa — só depois do primeiro frame é que o erro vira `event: error`.
- Arquivos: `ai/api/AiChatController.java`, `ai/application/AiSseEvent.java`, `ai/api/dto/AiChatRequest.java`.

---

## 4. ✅ F0 entregue — os payloads estruturados atravessam o SSE

> **Histórico:** até a F0, o SSE transmitia **apenas** o texto narrado; os payloads das tools iam só para o modelo
> e para a auditoria. O front não conseguia renderizar card, dialog pré-preenchido nem navegação. **Isso mudou.**

O `event: tool` (§3) entrega o **`ToolResult.payloadJson` verbatim** — o mesmo JSON que o gateway já produzia,
agora também espelhado ao cliente. Com ele o front consegue:

- **cards/tabelas determinísticos** — recebe o `byStatus`, não só o "12 cotações" do texto;
- **dialog de confirmação pré-preenchido** — recebe o `Draft` com `quotationId`/`confirmVia`;
- **navegar** — recebe `target`+`id`.

**Invariante de segurança:** o `payload` é o resultado **já escopado** (rodou sob o `EffectiveScope` do
solicitante) — exatamente o dado que o modelo ia narrar, só que estruturado. **Nenhum dado novo é exposto**;
nada cross-tenant. F0 é **transporte, não autorização**.

**Como funciona (backend):** o `GatewayToolCallback` empurra um `AiSseEvent.Tool` num `Sinks.Many` no `SUCCESS`
(e só nele); o `SpringAiAssistantRuntime` **mescla** esse canal com os tokens de narração via `Flux.merge` e
fecha com `Done`. O merge serializa o `onNext` para o assinante único (o controller) — a escrita no `SseEmitter`
sai de uma thread por vez, mesmo com a tool rodando noutra thread. Sem sink no `ToolContext` (eval, testes,
chamadas não-SSE) a emissão é **no-op**.

Desenho completo, concorrência e edge cases: `docs/plans/2026-07-19-ai-f0-sse-structured-events.md`.

---

## 5. Catálogo de tools — visão geral

11 tools. **`nature`**: `READ` executa e devolve dados; `DRAFT` propõe uma escrita (não commita). **`roles`**: quem
pode invocar (= filtro dos chips no front). **`scope`**: sempre `UNIT` (exceto `resumo_do_funil` que aceita `TENANT`).

| Tool | Nature | Roles | O que resolve | confirmVia (DRAFT) |
|---|---|---|---|---|
| `resumo_do_funil` | READ | O/A/M/**S** | Funil de cotações por status + taxa de conversão | — |
| `oportunidades` | READ | O/A/M/**S** | Cotações APROVADAS + PENDENTES a expirar, por urgência | — |
| `saude_financeira` | READ | O/A/M/**S**¹ | Caixa: recebido / a receber / vencido | — |
| `inadimplentes` | READ | O/A/M/**S**¹ | Lançamentos VENCIDOS (quem está devendo) | — |
| `indice_de_sinistralidade` | READ | O/A/M | Sinistros pagos ÷ receita contratada (o KPI mutualista) | — |
| `briefing_do_dia` | READ | O/A/M/**S**¹ | "Como está a operadora hoje?" (composto, tudo numa resposta) | — |
| `cliente_360` | READ | O/A/M/**S**¹ | Histórico do associado (cotações+contratos+sinistros+financeiro) | — |
| `navegar` | READ | O/A/M/**S**¹ | Resolve ref→id para o front abrir a tela | — |
| `converter_cotacao` | DRAFT | O/A/M/**S** | Vira uma cotação APROVADA em contrato | `ChangeQuotationStatusDialog` |
| `registrar_pagamento` | DRAFT | O/A/M | "A Maria pagou" → marca lançamento como PAGO | `ChangeFinancialEntryStatusDialog` |
| `avancar_status_sinistro` | DRAFT | O/A/M | Move o sinistro no fluxo (ABERTO→…→PAGO) | `ChangeSinistroStatusDialog` |

O = OWNER, A = ADMIN, M = MANAGER, S = SELLER. **¹ SELLER vê versão reduzida/escopada** (ver §7).

Agrupamento por **resultado** (útil para os chips e o onboarding do chat):

- **"Sei se estou saudável"** → `briefing_do_dia` · `saude_financeira` · `indice_de_sinistralidade` · `inadimplentes`
- **"Transformo resposta em dinheiro"** → `oportunidades`→`converter_cotacao` · `inadimplentes`→`registrar_pagamento` · `avancar_status_sinistro`
- **"Acho qualquer coisa em segundos"** → `cliente_360` · `navegar`

---

## 6. Shapes de retorno (o que o front renderiza) — por tool

> Todos os campos abaixo são os **nomes exatos dos records** (`ai/application/tool/*Result.java`). Datas saem em
> **ISO-8601** (string). Valores monetários são `BigDecimal` → chegam como **número/decimal em JSON**. Estes são os
> payloads que o backend precisa surfar pelo SSE (§4) para o front renderizar de forma **determinística** — os
> números na tela vêm **do JSON**, nunca "da boca do modelo".

### READ — cards/tabelas

**`resumo_do_funil`** → `FunnelResult`
```json
{ "period": "semana", "total": 12, "byStatus": { "PENDING": 5, "APPROVED": 3, "REJECTED": 1, "EXPIRED": 0, "CONVERTED": 3 }, "conversionRate": 25.0 }
```
Params do modelo: `{ "period": "hoje" | "semana" | "mes" }` (default `semana`).

**`oportunidades`** → `OportunidadesResult`
```json
{ "retornadas": 3, "maisDisponiveis": false,
  "items": [ { "quotationId": "uuid", "customerName": "João", "vehiclePlate": "ABC1D23",
               "monthlyFee": 100.00, "status": "PENDING|APPROVED", "expiresAt": "2026-07-20T03:00:00Z", "diasParaExpirar": 3 } ] }
```
`maisDisponiveis=true` ⇒ há mais além do limite (sem corte silencioso; ofereça refinar). Params: `{ "withinDays": "3" }`.

**`saude_financeira`** → `SaudeFinanceiraResult`
```json
{ "period": "mes", "totalReceitas": 1000.00, "totalDespesas": 150.00, "saldo": 850.00, "aReceber": 500.00, "vencido": 300.00 }
```
`totalReceitas`=recebido (PAGO); `aReceber`=PENDENTE+VENCIDO; `vencido`=VENCIDO. Params: `{ "period": "mes" }`.

**`inadimplentes`** → `InadimplentesResult`
```json
{ "totalVencidas": 4,
  "items": [ { "entryId": "uuid", "amount": 100.00, "dueDate": "2026-07-01T03:00:00Z",
               "diasEmAtraso": 16, "contractNumber": "2026-0147", "customerName": "Maria" } ] }
```
`entryId` alimenta o `registrar_pagamento` depois. `totalVencidas` pode ser > `items.length` (lista limitada). Params: nenhum.

**`indice_de_sinistralidade`** → `IndiceSinistralidadeResult`
```json
{ "period": "mes", "sinistrosPagos": 41000.00, "receitaContratada": 108000.00, "indicePercentual": 37.96 }
```
`indicePercentual` = sinistrosPagos ÷ receitaContratada × 100. Params: `{ "period": "mes" }`.

**`briefing_do_dia`** → `BriefingDoDiaResult` (composto — 1 resposta, ¼ do custo de 4 tool-calls)
```json
{ "funil": { ...FunnelResult... },
  "oportunidades": 3, "oportunidadesHaMais": true,
  "financeiro": { ...SaudeFinanceiraResult... } | null,      // null para SELLER
  "inadimplentesVencidas": 4 | null,                         // null para SELLER
  "sinistros": { "abertos": 2, "emAnalise": 1, "aguardandoPagamento": 3 } }
```
Params: nenhum. **SELLER recebe briefing reduzido** (`financeiro` e `inadimplentesVencidas` = `null`).

**`cliente_360`** → `Cliente360Result` (3 desfechos pelo campo `status`)
```json
// status = "ok"
{ "status": "ok", "message": null, "candidates": null,
  "cliente": { "customerId": "uuid", "name": "João", "email": "...", "phone": "...", "cpf": "...",
    "quotations": [ { "quotationId": "uuid", "status": "APPROVED", "createdAt": "..." } ],
    "contracts":  [ { "contractId": "uuid", "contractNumber": "2026-0147", "status": "ACTIVE" } ],
    "sinistros":  [ { "sinistroId": "uuid", "claimNumber": "SIN-2026-0003", "status": "EM_ANALISE",
                      "contractNumber": "2026-0147" } ],
    "financeiro": { "recebido": 300.00, "aReceber": 200.00, "vencido": 120.00 },
    "ultimaInteracao": "2026-07-10T12:00:00Z" } }

// status = "needs_disambiguation"  → o front mostra um seletor; NÃO escolhe sozinho
{ "status": "needs_disambiguation", "candidates": [ { "customerId": "uuid", "name": "Ana Silva", "cpf": "...", "phone": "..." } ], "cliente": null }

// status = "not_found"
{ "status": "not_found", "message": "Não encontrei associado com \"...\" no seu escopo.", "cliente": null }
```
Params: `{ "query": "nome, CPF, telefone ou nº de contrato", "customerId?": "uuid" }`. Resolução em ordem:
`customerId` (exato, tem prioridade — **o seletor de desambiguação deve reenviar o `customerId` do candidato**, não
CPF/telefone/nome) → `query` no formato `YYYY-NNNN` resolve o **dono do contrato** (se o contrato está no escopo;
senão cai na busca normal) → busca por nome/CPF/telefone/e-mail. Cada sinistro traz o `contractNumber` do contrato
dele. **SELLER** vê só os **próprios** registros do cliente (carteira do
cadastro é compartilhada por unidade, mas cotações/contratos/sinistros/financeiro são escopados ao vendedor).

**`navegar`** → `NavegarResult` (3 desfechos)
```json
// status = "resolved" → o FRONT mapeia target+id para a rota TanStack e navega
{ "status": "resolved", "target": "contract|quotation|sinistro|customer", "id": "uuid", "label": "Contrato 2026-0147", "options": null }
// status = "needs_disambiguation"
{ "status": "needs_disambiguation", "target": "customer", "options": [ { "id": "uuid", "label": "Ana Silva (111...)" } ] }
// status = "not_found"
{ "status": "not_found", "message": "Não encontrei o contrato \"...\" no seu escopo." }
```
Params: `{ "target": "contract|quotation|sinistro|customer", "ref": "nº, id ou nome" }`.
**O backend só resolve o id — a rota é do front** (as rotas TanStack vivem no repo do front; o backend não as conhece).

### DRAFT — draft-and-confirm (a IA propõe, o humano confirma)

Todo DRAFT devolve `{ status, reason, draft }`. `status` ∈ `"draft_ready"` | `"cannot_<x>"`. Quando `draft_ready`,
o front **abre o componente `confirmVia` pré-preenchido** com os campos do `draft`; o usuário confirma; **o front
chama o endpoint REST validado de sempre** (a escrita real). Quando `cannot_<x>`, o modelo narra o `reason`.

**`converter_cotacao`** → `ConverterCotacaoResult`
```json
{ "status": "draft_ready", "reason": null,
  "draft": { "action": "convert_quotation", "quotationId": "uuid", "customerName": "João",
             "vehiclePlate": "ABC1D23", "monthlyFee": 100.00, "adhesionFeeDiscounted": 160.00, "confirmVia": "ChangeQuotationStatusDialog" } }
```
`adhesionFeeDiscounted` é a adesão que será lançada na conversão; `null` quando a cotação não tem adesão.
Confirmação (front) → `PUT /api/v1/tenants/{t}/units/{u}/quotations/{quotationId}/status` com status **`CONVERTED`**
(dispara a criação do contrato + lançamentos financeiros). Params: `{ "quotationId": "uuid" }`. Recusa se a cotação
não está `APPROVED` ou está expirada.

**`registrar_pagamento`** → `RegistrarPagamentoResult`
```json
{ "status": "draft_ready", "reason": null,
  "draft": { "action": "register_payment", "entryId": "uuid", "amount": 250.00, "dueDate": "2026-07-01T03:00:00Z",
             "contractNumber": "2026-0147", "customerName": "Maria", "targetStatus": "PAGO", "confirmVia": "ChangeFinancialEntryStatusDialog" } }
```
Confirmação → `PUT /api/v1/tenants/{t}/units/{u}/financial-entries/{entryId}/status` com status **`PAGO`**.
Params: `{ "entryId": "uuid" }`. Recusa se o lançamento não é PENDENTE/VENCIDO.

**`avancar_status_sinistro`** → `AvancarStatusSinistroResult`
```json
{ "status": "draft_ready", "reason": null,
  "draft": { "action": "advance_sinistro_status", "sinistroId": "uuid", "claimNumber": "SIN-2026-0003",
             "customerName": "João", "currentStatus": "EM_ANALISE", "targetStatus": "APROVADO",
             "approvedAmount": 5000.00, "denialReason": null, "confirmVia": "ChangeSinistroStatusDialog" } }
```
Confirmação → `PUT /api/v1/tenants/{t}/units/{u}/sinistros/{sinistroId}/status` com o `targetStatus` (e `approvedAmount`
quando APROVADO / `denialReason` quando NEGADO). Params do modelo: `{ "sinistroId", "targetStatus", "reason?", "approvedAmount?" }`.
`sinistroId` aceita o UUID **ou** o nº `SIN-YYYY-NNNN` (o modelo repassa o nº que o usuário disse); o `draft.sinistroId`
devolvido é sempre o UUID.
Máquina de estados: `ABERTO→EM_ANALISE→APROVADO/NEGADO→PAGO`. Recusa transição inválida ou campo obrigatório ausente.

---

## 7. RBAC & escopo — o que cada papel vê

- **Escopo sempre da sessão (JWT), nunca do modelo.** `tenantId`/`unitId`/`sellerId` são congelados no
  `AiRequestScope`. O modelo só preenche parâmetros de negócio.
- **Chips filtrados por papel:** o front deve mostrar só os atalhos cujas `roles` (tabela §5) incluem o papel do
  usuário — mesma regra que gateia a tool (ninguém vê atalho que tomaria 403 / recusa).
- **SELLER vê versão reduzida:**
  - `indice_de_sinistralidade`, `registrar_pagamento`, `avancar_status_sinistro`: **indisponíveis** (não aparecem).
  - `resumo_do_funil`, `oportunidades`: só as cotações **do próprio vendedor**.
  - `saude_financeira`, `inadimplentes`, `cliente_360`: escopados aos **contratos do próprio vendedor**.
  - `briefing_do_dia`: **sem blocos financeiros** (`financeiro`/`inadimplentesVencidas` = `null`).
- **Sem visão tenant-wide na v1** — sempre a unidade ativa. (Toggle "todas as unidades" p/ OWNER/ADMIN é fase futura.)

---

## 8. Multi-turn / histórico de conversa (efêmero)

- **Como funciona:** o histórico é **só em memória**, com TTL (30 min default) e teto de turnos — **nada é
  persistido** (evita a superfície LGPD de guardar transcritos). Some no restart do backend.
- **O que o front faz:** **gera um `conversationId` opaco** (ex.: UUID) ao iniciar uma conversa e **reenvia o mesmo
  `conversationId`** em cada mensagem daquela conversa. **Sem `conversationId` ⇒ single-turn** (cada mensagem
  isolada, sem contexto). Ao "iniciar nova conversa", gere um novo id.
- Isolamento: a chave do store é `tenantId:userId:conversationId` — o mesmo `conversationId` de outro usuário
  **não** enxerga a sua conversa.
- Config backend: `app.ai.history.*` (max-conversations, max-turns-per-conversation, ttl). Arquivo:
  `ai/application/ConversationStore.java`.

---

## 9. Quota, limites e timeouts (o front deve tratar)

| Limite | Valor default | Efeito | Como surge para o usuário |
|---|---|---|---|
| Quota por tenant | 500 invocações/24h (`app.ai.quota.*`) | já estourada no início do turno: **o modelo nem é chamado**; estourada no meio: tool recusada (`DENIED`) | `event: notice` `QUOTA_EXCEEDED` (banner) **e** o texto "limite de uso atingido…" (fixo, ou narrado pelo modelo) |
| Rodadas de tool por turno | 5 (freio duro) | aborta o loop | narra "atingiu o limite de ações desta mensagem…" |
| Tamanho da mensagem | 2000 chars (`@Size`) | 400 na validação | erro de validação (Bean Validation) |
| Timeout do SSE | 300s (total do turno) | `event: error` `TIMEOUT` | mostrar aviso; manter o que já chegou |
| Timeout por tool | 30s | tool ERROR | narra "a ação demorou demais…" |

**Importante:** erros/recusas chegam ao front **como narração de texto** (o modelo explica) — invocações
`DENIED`/`ERROR` **não** emitem `event: tool`. A exceção é a **quota**, que além da narração emite `event: notice`
(`QUOTA_EXCEEDED`) para o front mostrar um banner.

**Quota já estourada no início do turno:** o backend checa a quota **antes** de chamar o modelo. Acima do limite,
o turno sai pronto, sem gastar token: `notice QUOTA_EXCEEDED` → um `token` com a mensagem fixa → `done`. O front
não precisa de tratamento especial (é a mesma sequência de eventos de sempre). Esse turno **não** entra no
histórico da conversa — quando a quota liberar, o modelo não vê a recusa como contexto.

---

## 10. System prompt (natureza guiada) — comportamento que o front verá

O assistente (arquivo `ai/application/AiSystemPrompt.java`) é instruído a: agir **só via tools**; **nunca inventar**
dados/ids; **nunca** preencher escopo; para escritas, **descrever a ação proposta** e deixar claro que o usuário
confirma na tela (nunca afirmar que executou); **recusar** fora do catálogo oferecendo 2-3 coisas que sabe fazer;
**pedir desambiguação** quando ambíguo; **sugerir 1 próximo passo** ao terminar. Isso é UX/comportamento — **não é
fronteira de segurança** (a barreira real é o catálogo/gateway). O front pode confiar que a narração segue esse tom.

---

## 11. Estados de UX que o front precisa cobrir

| Estado | Origem | UX sugerida |
|---|---|---|
| Streaming de texto | `event: token` | render markdown incremental + indicador "digitando" |
| Tool-card (READ) | `event: tool`, `nature:"READ"` | card/tabela determinística a partir do `payload` |
| Draft (DRAFT) | `event: tool`, `nature:"DRAFT"`, `payload.status="draft_ready"` | abrir `confirmVia` pré-preenchido → confirmar → PUT status |
| Desambiguação | `cliente_360`/`navegar` (`needs_disambiguation`) | seletor de candidatos → reenvia a escolha |
| Navegação | `navegar` (`resolved`) | mapear `target`+`id` → rota e navegar |
| Recusa/`not_found`/`cannot_x` | narração (e/ou evento) | mensagem clara + oferecer alternativa |
| Quota/limite/timeout | §9 | banner/toast; permitir retomar |
| Chat indisponível | `GET /ai/capabilities` → `enabled:false` (o `/chat` dá 404) | esconder a entrada do chat |

---

## 12. Faseamento sugerido do frontend (base para as estórias)

> Ordem pensada para entregar valor cedo e destravar o resto. **F0 (backend) já está entregue** — F2+ estão livres.

- **F0 — (backend) Eventos SSE estruturados. ✅ FEITO.** O SSE emite `token` / `tool` / `done` nomeados (§3, §4);
  o `payload` de cada tool bem-sucedida chega verbatim ao front. *Contrato de wire e shapes: §3 e §6.*
- **F1 — Shell do chat + streaming de texto + chips por papel.** Abrir o SSE, render markdown token-a-token,
  chips de sugestão filtrados por RBAC (§5/§7), esconder o chat se o endpoint for 404 (§3), tratar timeout/erro (§9).
- **F2 — Tool-cards de leitura.** Renderizar os READ determinísticos a partir do `payload` do `event: tool`:
  `resumo_do_funil`, `saude_financeira`, `inadimplentes`, `indice_de_sinistralidade`, `oportunidades`, `briefing_do_dia`.
- **F3 — Draft-and-confirm.** Consumir o `event: tool` de `nature:"DRAFT"` → abrir o `confirmVia` pré-preenchido → confirmar → chamar o PUT
  status de sempre: `converter_cotacao`, `registrar_pagamento`, `avancar_status_sinistro` (§6). Reusa dialogs existentes.
- **F4 — Contexto rápido.** `cliente_360` (view 360 + desambiguação) e `navegar` (resolve→rota, com desambiguação).
- **F5 — Multi-turn + polimento.** `conversationId` (§8), sugestão de próximo passo pós-resposta, UX de quota/erros,
  cancelamento de stream ao trocar de pergunta.

Cada tool desta doc tem: **nome · nature · roles · params do modelo · shape de retorno · (se DRAFT) confirmVia + PUT
de confirmação** — insumo direto para escrever uma estória por tool dentro de cada fase.

---

## 13. Referência de arquivos (backend)

| Peça | Arquivo |
|---|---|
| Endpoint SSE | `ai/api/AiChatController.java` |
| Disponibilidade + tools do usuário | `ai/api/AiCapabilitiesController.java`, `ai/api/dto/AiCapabilitiesResponse.java` |
| Eventos do stream (token/tool/done) | `ai/application/AiSseEvent.java`, `ai/application/AiToolEventEmitter.java` |
| DTO de request | `ai/api/dto/AiChatRequest.java` |
| Captura/validação de escopo | `ai/application/AiScopeFactory.java`, `ai/domain/AiRequestScope.java`, `ai/domain/EffectiveScope.java` |
| Runtime (Spring AI) | `ai/infrastructure/SpringAiAssistantRuntime.java`, `ai/application/AssistantRuntime.java` |
| Gateway (choke point) | `ai/application/ToolGateway.java`, `ai/application/GatewayToolCallback.java` |
| Catálogo / spec | `ai/application/AiToolRegistry.java`, `ai/application/AiTool.java`, `ai/application/AiToolSpec.java` |
| Tools + params/results | `ai/application/tool/*` |
| Quota | `ai/application/AiQuotaGuard.java` |
| Histórico efêmero | `ai/application/ConversationStore.java` |
| Auditoria | `ai/application/AiToolAuditor.java`, `ai/domain/entity/AiToolInvocation.java` |
| System prompt | `ai/application/AiSystemPrompt.java` |
| Config | `application.properties` (`spring.ai.*`, `app.ai.quota.*`, `app.ai.history.*`) |
| Discovery/decisões | `docs/2026-07-11-ai-assistant-module.md` |
