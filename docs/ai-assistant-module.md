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
└─────────┘   SSE: tokens de texto            ▼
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
  (`@ConditionalOnExpression`). **Sem chave → o endpoint responde 404** → **o front deve esconder o chat**
  quando o `/ai/chat` não existir. (Sugestão: um probe leve ou uma flag de config exposta em outro lugar.)

### Resposta — Server-Sent Events (streaming)

O corpo é um stream SSE. **Cada evento `data:` é uma _string JSON_** (um "token" de texto do modelo). O front faz
`JSON.parse` de cada `data:` e **concatena** para formar a narração em **markdown**, renderizada token-a-token.

```
data: "Seu "
data: "funil "
data: "essa semana: **5 cotações**"
data: "..."
```

Por que JSON-encodado: um token pode conter `\n` (markdown/listas). Sem o encode, a quebra de linha quebraria o
framing do SSE. **Sempre `JSON.parse(event.data)`** — nunca use `event.data` cru.

- **Timeout do SSE:** 120s (`SSE_TIMEOUT_MS`). O front deve tratar o encerramento (completo/erro/timeout).
- **Cancelamento:** se o cliente desconecta, o backend descarta a subscription (para o loop de tools e o custo).
  O front deve fechar o `EventSource`/stream ao trocar de pergunta ou sair da tela.
- Arquivos: `ai/api/AiChatController.java`, `ai/api/dto/AiChatRequest.java`.

---

## 4. ⚠️ Gap crítico de integração — LEIA ANTES DE FASEAR O FRONT

**Hoje o SSE transmite APENAS o texto narrado pelo modelo.** Os **payloads estruturados das tools** (os JSONs de
`FunnelResult`, os `Draft` de conversão/pagamento, o `NavegarResult` com `target`+`id`, etc.) **NÃO são enviados
ao cliente** — eles vão para o **modelo** (que narra por cima) e para a **auditoria** (`ai_tool_invocation`), mas
**não atravessam o SSE**.

Consequência prática: **com o contrato atual, o front só recebe texto.** Ele **não tem** os dados estruturados para:

- renderizar **cards/tabelas determinísticos** (o modelo diz "5 cotações", mas o front não recebe o `byStatus`);
- abrir um **dialog de confirmação pré-preenchido** (não recebe o `Draft` com `quotationId`/`confirmVia`);
- **navegar** (não recebe `target`+`id`).

### Decisão de arquitetura que a fase F0 do front precisa destravar

Para o front renderizar tool-cards, draft-and-confirm e navegação (o valor real do módulo), o **backend precisa
emitir eventos SSE estruturados** além dos tokens de texto. **Contrato final** (especificado em detalhe no plano
`docs/plans/2026-07-19-ai-f0-sse-structured-events.md`) — **eventos SSE nomeados**, com um **único evento `tool`**
que subsome cards/drafts/navegação (o front roteia o render por um registry `tool → renderer`):

```
event: token   data: "texto..."                                             // narração (como hoje)
event: tool    data: {"tool":"resumo_do_funil","nature":"READ","payload":{...FunnelResult...}}
event: tool    data: {"tool":"converter_cotacao","nature":"DRAFT","payload":{"status":"draft_ready","draft":{...,"confirmVia":"ChangeQuotationStatusDialog"}}}
event: tool    data: {"tool":"navegar","nature":"READ","payload":{"status":"resolved","target":"contract","id":"...","label":"Contrato 2026-0147"}}
event: done    data: {"conversationId":"c-8f3a..."}
```

Os **shapes dos `payload` já existem e estão estáveis** (§6) — o `ToolGateway` já produz o `ToolResult.payloadJson`.
O trabalho de F0 é **surfá-los pelo SSE** (mesclar um canal de eventos de tool à narração no `SpringAiAssistantRuntime`
+ `AiChatController`), e o front consumi-los por `event:` nomeado. **Enquanto F0 não existir, o front consegue apenas
o chat de texto (F1).** Ver o plano F0 para o desenho backend (Reactor `Sinks`+`merge`), concorrência, testes e
consumo no front.

> **Resumo para o planejador de estórias:** trate "expor eventos estruturados no SSE" como **pré-requisito de
> backend (F0)** das fases de renderização de tool (F2+). Sem ele, só dá para entregar o chat de texto puro.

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
    "sinistros":  [ { "sinistroId": "uuid", "claimNumber": "SIN-2026-0003", "status": "EM_ANALISE" } ],
    "financeiro": { "recebido": 300.00, "aReceber": 200.00, "vencido": 120.00 },
    "ultimaInteracao": "2026-07-10T12:00:00Z" } }

// status = "needs_disambiguation"  → o front mostra um seletor; NÃO escolhe sozinho
{ "status": "needs_disambiguation", "candidates": [ { "customerId": "uuid", "name": "Ana Silva", "cpf": "...", "phone": "..." } ], "cliente": null }

// status = "not_found"
{ "status": "not_found", "message": "Não encontrei associado com \"...\" no seu escopo.", "cliente": null }
```
Params: `{ "query": "nome, CPF ou telefone" }`. **SELLER** vê só os **próprios** registros do cliente (carteira do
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
             "vehiclePlate": "ABC1D23", "monthlyFee": 100.00, "adesao": 200.00, "confirmVia": "ChangeQuotationStatusDialog" } }
```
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
| Quota por tenant | 500 invocações/24h (`app.ai.quota.*`) | tool recusada (`DENIED`) | o modelo narra "limite de uso atingido…" |
| Rodadas de tool por turno | 5 (freio duro) | aborta o loop | narra "atingiu o limite de ações desta mensagem…" |
| Tamanho da mensagem | 2000 chars (`@Size`) | 400 na validação | erro de validação (Bean Validation) |
| Timeout do SSE | 120s | stream encerra | tratar `onTimeout`/erro do stream |
| Timeout por tool | 30s | tool ERROR | narra "a ação demorou demais…" |

**Importante:** quota/erros/recusas hoje chegam ao front **como narração de texto** (o modelo explica). Se F0
expuser eventos estruturados, considere um `event: error`/`event: denied` para o front reagir (ex.: banner de quota).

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
| Streaming de texto | tokens SSE | render markdown incremental + indicador "digitando" |
| Tool-card (READ) | `tool_result` (pós-F0) | card/tabela determinística a partir do JSON |
| Draft (DRAFT) | `draft` (pós-F0) | abrir `confirmVia` pré-preenchido → confirmar → PUT status |
| Desambiguação | `cliente_360`/`navegar` (`needs_disambiguation`) | seletor de candidatos → reenvia a escolha |
| Navegação | `navegar` (`resolved`) | mapear `target`+`id` → rota e navegar |
| Recusa/`not_found`/`cannot_x` | narração (e/ou evento) | mensagem clara + oferecer alternativa |
| Quota/limite/timeout | §9 | banner/toast; permitir retomar |
| Chat indisponível | endpoint 404 (sem API key) | esconder a entrada do chat |

---

## 12. Faseamento sugerido do frontend (base para as estórias)

> Ordem pensada para entregar valor cedo e destravar o resto. **F0 é pré-requisito de backend** das fases de tool.

- **F0 — (backend) Eventos SSE estruturados.** Surfar `tool_result` / `draft` / `navigate` / `done(conversationId)`
  além dos tokens de texto (§4). Sem isso, só F1 é possível. *Entregável: contrato de eventos + shapes já definidos aqui.*
- **F1 — Shell do chat + streaming de texto + chips por papel.** Abrir o SSE, render markdown token-a-token,
  chips de sugestão filtrados por RBAC (§5/§7), esconder o chat se o endpoint for 404 (§3), tratar timeout/erro (§9).
- **F2 — Tool-cards de leitura.** Renderizar os READ determinísticos a partir do `tool_result`:
  `resumo_do_funil`, `saude_financeira`, `inadimplentes`, `indice_de_sinistralidade`, `oportunidades`, `briefing_do_dia`.
- **F3 — Draft-and-confirm.** Consumir `draft` → abrir o `confirmVia` pré-preenchido → confirmar → chamar o PUT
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
