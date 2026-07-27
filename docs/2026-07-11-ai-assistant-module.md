# Módulo de IA — Assistente guiado da operadora — Discovery

> **Data:** 2026-07-11 · **Status:** discovery (nenhuma linha de código) · **Escopo:** backend (Spring AI) + front (chat)
> · **Reviews (fim do doc, verificados contra o código):** [Review de discovery](#review-de-discovery--2026-07-11-verificado-contra-o-código) (segurança · arquitetura · performance · produto) · [Recomendação de catálogo e guardrails](#recomendação-de-catálogo-e-guardrails--2026-07-11-verificado-contra-o-código) (tools de maior valor + ToolGateway)

Camada de linguagem natural sobre os dados **já existentes e já isolados por tenant** da Star Next.
Não é "mais um chatbot": é um **assistente guiado** que responde perguntas sobre o painel da operadora
(cotação, contrato, sinistro, funil, produção) e **propõe ações** que o usuário confirma na UI que já existe.

O valor não está no chat — está no **function calling** (tool use) bem desenhado. O chat é só a interface.

## Decisões tomadas (v1)

| Dimensão | Decisão | Consequência |
|---|---|---|
| **Público** | Interno — operadora/vendedor sobre o próprio painel | Sem superfície B2C; risco menor |
| **Runtime** | **Spring AI** no backend Java (não BFF Node/Vercel AI SDK) | Isolamento multi-tenant, RBAC e auditoria **de graça** |
| **Escrita** | **Draft-and-confirm** — IA propõe, humano confirma | LLM fica **fora do caminho do commit** |
| **Alcance** | Chat **global** — um ponto de entrada ("pergunte à operadora") | Discoverability alta; escopo controlado pelo catálogo |
| **Conhecimento** | Só **dados vivos** via tools — **sem RAG** na v1 | RAG sobre `SOP/`/`docs/` fica pra fase futura |
| **Natureza** | **Guiado** — sugere o possível; recusa e redireciona o resto | Menos custo, menos alucinação, mais confiança |
| **Provider** | Camada de tools desacoplada; default recomendado **Claude** (forte em tool use e pt-BR) | Trocável sem reescrever o módulo |

## Princípio central: o catálogo de tools é a fonte única da verdade

O conjunto de tools registradas no `ChatClient` do Spring AI define, ao mesmo tempo:

- **o que a IA pode fazer** — boundary de execução;
- **o que a IA oferece** — os chips de sugestão;
- **o que a IA recusa** — fora do catálogo → não faz.

Uma lista, três funções. Não existe "capacidade fantasma": o que a IA sugere é literalmente o que ela
executa. Na prática, o produto é mais um **command palette em linguagem natural** do que um ChatGPT —
global no acesso, estreito no escopo.

## Regras invioláveis (segurança)

Um LLM com function calling é, na prática, um usuário que "inventa" chamadas de API. As barreiras:

1. **Escopo nunca vem do modelo.** `tenantId` sempre do `TenantContextHolder`/sessão, `unitId` do contexto.
   O modelo só preenche parâmetros de **negócio** (status, datas, filtros) — jamais escopo ou identidade.
   Esse é o vetor nº 1 de vazamento cross-tenant e ele fica fechado por construção no Spring AI.
2. **RBAC mora na tool, não no prompt.** A mesma `@PreAuthorize` que protege o endpoint protege a tool.
   Um SELLER que tentar algo de OWNER toma o mesmo 403. Instrução em system prompt **não é fronteira de
   segurança** — usuário interno pode tentar jailbreak; a barreira real é não existir tool pra aquilo.
3. **Toda tool call é auditada** pelo mesmo trilho de domain events que o resto do sistema. É preciso
   responder depois "o quê a IA fez, em nome de quem".

## Arquitetura

### Backend (Spring AI) — o grosso do trabalho

- Módulo novo nas convenções do backend (ver skill `star-backend-modulo`).
- **Tools = métodos Java** que chamam os **mesmos services** dos controllers existentes → herdam
  tenant isolation + RBAC + auditoria.
- **`ChatClient`** com o catálogo de tools registrado + system prompt que impõe a natureza guiada
  (sugerir o possível, recusar e redirecionar o resto).
- **Persistência de conversa:** entidades novas `ChatConversation` / `ChatMessage` escopadas por
  tenant/unit/user + migration Flyway. Histórico por usuário.
- **Streaming** exposto via SSE.

### Front (chat) — controller fino

- Componente de chat novo em `star_protecao_web/components/` consumindo o SSE (render token-a-token).
- **Chips de sugestão** à entrada, filtrados por papel/unidade (mesma regra de RBAC que gateia a tool
  filtra a sugestão — ninguém vê atalho que tomaria 403).
- **Sugestão de próximo passo** após cada resposta ("Quer abrir a mais antiga?").
- Estado de conversa e tools vivem no **backend**; a página só orquestra (padrão da casa).

### Duas naturezas de tool

- **Leitura** → executa direto. Ex: "quantas cotações pendentes", "produção do vendedor X",
  "sinistros travados há +30 dias".
- **Escrita** → **draft-and-confirm**: a IA **não commita**. Emite uma *ação proposta* estruturada;
  o front renderiza reaproveitando o que já existe — `FormSheet` pré-preenchido (create) ou
  `Change<Entity>StatusDialog` (transição) — e **o humano confirma**. A escrita real passa pelo
  endpoint validado de sempre. Alucinação de parâmetro vira, no pior caso, um formulário errado que o
  humano corrige — nunca dado gravado errado.

## Fase 0 — Catálogo de tools (proposto)

O catálogo define o módulo. Recorte alinhado aos três loops que mais consomem o dia de uma operadora de
proteção veicular. **★ = v1 essencial.**

### Leitura (executa direto)

| Tool | O que resolve | Params que o modelo preenche | Escopo / RBAC |
|---|---|---|---|
| ★ **resumo_do_funil** | "Como está meu funil essa semana?" — contagem de cotações por status (pendente/aprovada/convertida) | período | SELLER = as dele · gestão = unidade |
| ★ **cotacoes_a_expirar** | "Quais cotações estão prestes a expirar?" — evita perder venda por inércia | janela (ex: próximos 3 dias) | SELLER = as dele · gestão = unidade |
| ★ **cotacoes_aguardando_conversao** | Cotações **APPROVED** ainda não viradas em contrato — leads quentes pra fechar | — | SELLER = as dele · gestão = unidade |
| ★ **sinistros_travados** | "Quais sinistros estão parados há +X dias?" — SLA operacional | status-alvo, dias parado | gestão (MANAGER+) |
| ★ **cliente_360** | "Me mostra o histórico do cliente João" — cotações, contratos e sinistros dele num resumo | nome/documento do cliente | escopado ao tenant/unit |
| **producao_do_time** | Ranking de vendedores por conversão/volume no período | período, métrica | MANAGER+ (SELLER não vê time) |
| **contratos_a_vencer** | Contratos ACTIVE perto do vencimento — retenção/renovação | janela | gestão |
| **recebiveis_em_atraso** | Lançamentos financeiros VENCIDO/PENDENTE (quando o módulo Financeiro subir) | status, período | OWNER/ADMIN/MANAGER (SELLER não vê financeiro) |

### Escrita (draft-and-confirm — IA propõe, humano confirma)

| Tool | O que resolve | Params do modelo | Confirma via | RBAC |
|---|---|---|---|---|
| ★ **converter_cotacao** | Vira uma cotação APPROVED em contrato — **a ação de dinheiro** | id da cotação | `FormSheet` de contrato pré-preenchido | quem já pode converter |
| ★ **avancar_status_sinistro** | ABERTO→EM_ANALISE→APROVADO/NEGADO→PAGO | id + status-alvo (+motivo) | `ChangeSinistroStatusDialog` | MANAGER+ |
| **decidir_cotacao** | Aprovar/rejeitar uma cotação pendente | id + APPROVED/REJECTED (+motivo) | `ChangeQuotationStatusDialog` | quem já decide |
| **nova_cotacao** | Inicia cotação pra um cliente existente | cliente + veículo + plano | `FormSheet` de cotação pré-preenchido | SELLER+ |

### Utilitário

| Tool | O que resolve |
|---|---|
| ★ **navegar** | "Abre o contrato 4821", "me leva pro sinistro do João" — resolve e navega (barato, TanStack Router) |

### V1 essencial (as 8 com ★) — os três loops

- **Não perder venda** → `resumo_do_funil`, `cotacoes_a_expirar`, `cotacoes_aguardando_conversao`, `converter_cotacao`
- **Não deixar sinistro travar** → `sinistros_travados`, `avancar_status_sinistro`
- **Achar contexto rápido** → `cliente_360`, `navegar`

Uma tool de escrita de baixo atrito (`converter_cotacao`, que a pessoa faria de qualquer jeito) e uma de
médio (`avancar_status_sinistro`, com dialog de confirmação). O restante da tabela vira **Fase 1.5**.

## Faseamento

- **Fase 0 — Catálogo:** definido acima (v1 essencial = as 8 ★). Cada tool = nome · o que responde/faz ·
  parâmetros que o *modelo* preenche · escopo/RBAC · (se escrita) componente que confirma.
- **Fase 1 — v1 deste doc:** read-only Q&A + navegação + primeiras ações draft-and-confirm, guiado,
  chat global, sem RAG.
- **Fase 2 — ações ampliadas:** promover ações baixo-risco e reversíveis (nota, follow-up) a execução
  direta com confirmação leve. Alto impacto (status de sinistro, cancelar contrato) segue com humano no meio.
- **Fase 3 — RAG sobre `SOP/`/`context/`/`docs/`:** cobrir dúvidas de processo ("como funciona o fluxo
  de sinistro?") além de dados vivos. Híbrido: tools pro "quanto/quais/quem", RAG pro "como/por quê".
- **Fase 4 — proativo:** resumos e alertas ("3 cotações vão expirar amanhã").

## Assinatura das tools ★ (spec)

Retornos ancorados nos DTOs reais (`types.ts`). **Nenhuma tool recebe `tenantId`/`unitId`/`sellerId`** —
o backend resolve o escopo pela sessão/papel. O modelo só preenche parâmetros de negócio (abaixo).

### Reuso vs. novo no backend

Insight de esforço: nem tudo precisa de query nova.

| Tool | Fonte de dados |
|---|---|
| `resumo_do_funil` | **Reusa** `DashboardMetrics.quotations` (byStatus + conversionRate) — estender p/ escopo SELLER |
| `producao_do_time` (1.5) | **Reusa** `DashboardMetrics.sellers` (conversão, goalProgress) |
| `cotacoes_aguardando_conversao` | **Reusa** lista de cotações filtrada por `status=APPROVED` |
| `cotacoes_a_expirar` | **Nova** query — filtro por janela de `expiresAt` |
| `sinistros_travados` | **Nova** query — depende de "tempo no status" (ver ⚠️ abaixo) |
| `cliente_360` | **Nova** agregação — compõe customer + cotações + contratos + sinistros |
| `navegar` | Resolve ref→id (lookup leve); navegação é no front |
| `converter_cotacao` / `avancar_status_sinistro` | **Reusam** os endpoints de escrita já validados |

### Leitura

**`resumo_do_funil`** — "como está meu funil essa semana?"
- Params: `period` (`hoje` | `semana` | `mes` | `{from,to}`; default `semana`).
- Retorno: `{ byStatus: Record<QuotationStatus, number>, conversionRate, total }`.
- Escopo: SELLER → só as dele · gestão → unidade (resolvido no backend).

**`cotacoes_a_expirar`** — evita perder venda por inércia
- Params: `withinDays` (default 3).
- Filtro: `status ∈ {PENDING, APPROVED}` e `expiresAt` entre agora e agora+`withinDays`.
- Retorno: lista `{ id, customer.name, vehicle.plate, seller.name, status, expiresAt }` ordenada por `expiresAt` asc.
- Escopo: SELLER → dele · gestão → unidade.

**`cotacoes_aguardando_conversao`** — leads quentes pra fechar
- Params: nenhum (opcional `orderBy`).
- Filtro: `status = APPROVED`.
- Retorno: lista `{ id, customer.name, vehicle.plate, pricing.monthlyFee, seller.name, createdAt }`.

**`sinistros_travados`** — SLA operacional
- Params: `status?` (default os não-terminais `ABERTO`/`EM_ANALISE`), `stuckForDays` (default 30).
- Retorno: `{ id, claimNumber, status, customer.name, contract.contractNumber, occurredAt }`.
- Escopo: MANAGER+.
- ⚠️ **Decisão de backend:** o `Sinistro` DTO não tem "quando entrou no status atual". "Travado há X dias"
  precisa de um timestamp de transição (derivar da auditoria) ou aproximar por `createdAt`/`occurredAt`.
  Resolver antes de implementar.

**`cliente_360`** — histórico consolidado do associado
- Params: `query` (nome, CPF ou telefone).
- Comportamento: resolve o cliente; **se ambíguo, devolve candidatos pra desambiguar** (não escolhe sozinho).
- Retorno: `{ customer, quotations: [{id,status}], contracts: [{id,contractNumber,status}], sinistros: [{id,claimNumber,status}], ultimaInteracao }`.

### Utilitário

**`navegar`** — "abre o contrato 4821"
- Params: `target` (`contract`|`quotation`|`sinistro`|`customer`), `ref` (número/id/nome).
- Comportamento: resolve `ref`→id e devolve a rota TanStack; **o front navega**. Ambíguo → lista opções. Sem mutação.

### Escrita (draft-and-confirm)

**`converter_cotacao`** — a ação de dinheiro
- Params: `quotationId` (modelo resolve a partir do contexto/nome).
- Pré-condição: `status = APPROVED` (senão a tool **recusa e explica**).
- Draft: devolve proposta de contrato pré-preenchida (customer/vehicle/pricing herdados) → front abre o `FormSheet` de contrato.
- Commit: humano confirma → POST no endpoint validado de sempre. **O LLM não commita.**

**`avancar_status_sinistro`** — mover o sinistro no fluxo
- Params: `sinistroId`, `targetStatus` (`SinistroStatus`), `reason?`, `approvedAmount?`.
- Campos exigidos por destino (espelha o `ACTION_CONFIG` do `ChangeSinistroStatusDialog`): `NEGADO`→`denialReason`;
  `APROVADO`→`approvedAmount`; `PAGO`→(`paidAt` automático).
- Draft: abre o `ChangeSinistroStatusDialog` já no status-alvo; humano confirma.
- Commit: PUT status no endpoint validado — **o backend valida a transição de fato**. RBAC MANAGER+.

## System prompt guiado (diretrizes)

O que impõe a natureza "assistente guiado, não chat livre". É UX/comportamento — **não é fronteira de
segurança** (essa mora na tool):

- **Persona:** assistente operacional da Star Next, dentro do painel da operadora. pt-BR, objetivo, direto.
- **Só age via tools registradas.** Nunca inventa dados, números, ids ou capacidades.
- **Nunca preenche escopo** (`tenantId`/`unitId`/`sellerId`) — o backend resolve pela sessão.
- **Escrita:** nunca afirma que executou; descreve a ação **proposta** e deixa claro que o usuário confirma na tela.
- **Fora do catálogo:** recusa curta + oferece 2–3 coisas que sabe fazer (filtradas pelo papel do usuário).
- **Ambiguidade** (cliente/contrato com vários matches): pede desambiguação, não escolhe sozinho.
- **Ao terminar:** sugere 1 próximo passo possível dentro do catálogo.
- **Não conversa fora de escopo** — redireciona gentilmente em vez de divagar.

## Em aberto

- **`sinistros_travados` — "tempo no status"** (⚠️ acima): derivar da auditoria ou aproximar por
  `createdAt`/`occurredAt`. Decisão de backend antes de implementar.
- **`resumo_do_funil` escopado a SELLER** — estender `DashboardMetrics` ou nova query leve.
- **Escopo de conversa** — descartável/curta e orientada a tarefa? Histórico por quanto tempo?
- **Modelo/provider concreto** e limites de custo/latência.
- **Chat global vs. contextual** — v1 é global; avaliar copiloto contextual por tela (que já sabe que
  você está no sinistro 4821) numa fase futura.

---

**Próximo passo:** abrir o módulo backend com a skill `star-backend-modulo` — começar pelas tools que
**reusam** endpoints (`cotacoes_aguardando_conversao`, `resumo_do_funil`) pra validar o loop
Spring AI + function calling ponta-a-ponta antes das queries novas.

---

# Review de discovery — 2026-07-11 (verificado contra o código)

> Revisão multi-agente (Claude Fable 5) — 4 dimensões (segurança/multi-tenant, fit arquitetural,
> performance/custo, produto/UX). **Método:** cada afirmação do discovery foi conferida contra o código
> real do backend, não contra a documentação. Achados ancorados em `arquivo:linha`. Os 4 agentes
> **convergiram independentemente** nos mesmos furos estruturais — alta confiança de que são reais.

## Veredito

O **desenho de produto é sólido** (catálogo como fonte única da verdade, draft-and-confirm tirando o LLM
do commit, escopo fora do modelo). O problema está nas **3 "Regras invioláveis": elas se apoiam em
mecanismos que hoje não existem na forma que o doc assume**. A frase "isolamento, RBAC e auditoria
**de graça**" é factualmente falsa — os três moram na camada de *controller*, e as tools chamam
*services*, que não têm nenhum deles. Não mata o projeto, mas muda a estimativa de esforço e precisa ser
resolvido no papel **antes** de sair do discovery.

## 🔴 Bloqueadores estruturais (convergência dos 4 agentes)

### B1. RBAC não é herdado — `@PreAuthorize` só existe em controllers
Grep confirma: **zero** `@PreAuthorize` em qualquer `*Service`; as 22 ocorrências são todas controllers +
`SecurityConfig`. O `tenantAccessValidator.validateAccess()` também é chamado no handler, nunca no service
— que recebe `unitId` como parâmetro e **confia nele** (`QuotationService.java:231`,
`SinistroService.java:288`, `DashboardService.java:44`). Uma tool que injeta `QuotationService` e chama
direto roda **sem RBAC e com o `unitId` que passarem**. Um SELLER não "toma o mesmo 403" — toma o resultado.
→ **Ação:** um **ToolGateway** explícito por tool que replique o contrato do controller: resolve
identidade/escopo da sessão → `validateUnitAccess(tenantId, unitId)` → checa role programaticamente →
só então delega ao service. Testes de segurança por tool (SELLER chamando tool MANAGER+ ⇒ negado) como
critério de aceite da Fase 1.

### B2. `TenantContextHolder` (ThreadLocal) quebra em streaming SSE — e o conserto ingênuo vaza cross-tenant
`TenantContextHolder` é ThreadLocal puro (`shared/security/TenantContextHolder.java:7`), **limpo no
`finally`** do `JwtAuthenticationFilter` (`:70-72`) assim que o dispatch async começa — enquanto o stream
ainda está vivo. As tools do Spring AI executam em thread do scheduler do Reactor: `getCurrentTenant()`
retorna `null` e o `SecurityContextHolder` está vazio (⇒ `@PreAuthorize` da tool falha fechado). O
"conserto" clássico (`MODE_INHERITABLE` / setar o ThreadLocal em thread de pool) é **exatamente** o vetor
de vazamento — a thread reciclada retém o tenant do request anterior. O projeto **já não confia em
ThreadLocal para cruzar threads**: os domain events carregam `tenantId`/`unitId` no payload
(`SinistroStatusChangedEvent.java:16-17`) e o `notificationExecutor` (`AsyncConfig.java`) não tem
`TaskDecorator`.
→ **Ação:** capturar um `AiRequestScope { tenantId, unitId, userId, role, sellerId }` imutável **na thread
do request** (antes de abrir o stream) e passá-lo às tools via `ToolContext` do Spring AI. Proibir por teste
que qualquer código de IA leia `TenantContextHolder`/`SecurityContextHolder`. **É o risco técnico nº 1 do módulo.**

### B3. Chat "global" × services keyed por `unitId` — o doc não define quem escolhe a unidade
Todo o data-layer é unit-scoped (`DataScopeSpecs.inUnit(unitId)` em `QuotationService.java:138`,
`SinistroService.java:77`), mas o JWT carrega `unit_ids` no **plural** e OWNER/ADMIN veem o tenant inteiro
(`TenantAccessValidator.java:42-43`). "`unitId` do contexto" (regra 1) não diz *que* contexto. Se a resposta
for "o modelo infere de qual unidade o usuário fala" → escopo vindo do modelo, violando a própria regra 1.
→ **Ação:** front envia `unitId` ativo como campo estruturado; backend valida com `validateUnitAccess` antes
de abrir o stream e congela no `AiRequestScope`. Para OWNER/ADMIN "visão tenant", definir explicitamente
quais tools aceitam escopo tenant-wide — não iterar unidades escolhidas pelo modelo.

## 🟠 Correções factuais ao doc (verificadas no código)

| Doc afirma | Realidade no código | Ação |
|---|---|---|
| "Toda tool call é auditada pelo mesmo trilho" | `AuditLogListener` (`audit/application/listener/AuditLogListener.java:27-107`) só tem 5 handlers, todos `STATUS_CHANGED`. **Leituras não geram evento** → 7 das 8 tools ★ passam sem rastro; nem o *draft* seria auditado. | Trilho **novo e síncrono** `ai_tool_invocation` + migration Flyway |
| `converter_cotacao` → "FormSheet de contrato + POST" | **Não existe POST de contrato** (`ContractController.java:36-62` só tem `list`/`getById`/`PUT status`). Conversão = `PUT` status da cotação → `CONVERTED`, contrato nasce via `ContractCreationListener.java:25-33`. | Confirm correto é `ChangeQuotationStatusDialog`; corrigir o fluxo no doc |
| "Em aberto: `resumo_do_funil` escopo SELLER" | **Já implementado** — `DashboardService.java:53-64` + `buildSellerQuotationStats` (`:213-216`) sobre `QuotationRepository.countGroupedByStatusForSellerInPeriod`. | Remover do "Em aberto" (−esforço) |
| `sinistros_travados` "derivar da auditoria" | Furado: `audit_logs` não tem `unit_id`; sinistros nunca-transicionados (os mais travados) não têm linha de auditoria; MANAGER nem lê audit (`AuditLogController.java:31` = OWNER/ADMIN). `Sinistro.java:45-77` não tem timestamp de transição. | Coluna `status_changed_at` no `Sinistro` + backfill. **Cortar da v1** |
| "próxima migration V37" (CLAUDE.md) | Última real é **V45** (`V45__audit_log_user_id_nullable.sql`) → próxima **V46** | — |
| `recebiveis_em_atraso` "quando o Financeiro subir" | Módulo `financial` já está no main (PR #47) | Promover a nota |

⚠️ **Risco de fundação não mencionado no doc:** o repo está em **Spring Boot 4.0.3** (`build.gradle.kts:4`),
o que **força Spring AI 2.0** (GA de 12/jun/2026, ~1 mês). Spring AI 1.x não roda em Boot 4. Não é
bloqueador — só significa construir um módulo "fundamental" sobre um major recém-lançado, com docs/exemplos
da comunidade majoritariamente em 1.x. **Mitigação:** pôr o Spring AI atrás de uma interface própria
(`AssistantRuntime`), versão pinada; plano B é o loop direto na API do provider (~200-300 linhas), que
preserva 100% do design (o catálogo, draft-and-confirm e services sobrevivem à troca).

## ⚡ Custo & performance (o "Em aberto" quantificado)

- **Custo é o único que escala por *pergunta*, não por tenant**, e é invisível até a fatura. ~$0,02-0,04/
  pergunta com cache (Sonnet); cenário pesado **$290-490/operadora/mês**. → **Sonnet** no loop principal,
  **Haiku** para `navegar`/lookups, **não usar Opus na v1**. Prompt caching obrigatório + limites hard
  (máx 3 rodadas de tool, timeout 30s, tool results truncados, histórico ~10 msgs).
- **Índice faltando:** `quotations.expires_at` não é indexado (`V23__create_quotations_table.sql:22-25`).
  Migration V46 com índice parcial atende `cotacoes_a_expirar` **e** o job de expiração:
  `CREATE INDEX idx_quotations_expiring ON quotations(unit_id, expires_at) WHERE status IN ('PENDING','APPROVED');`
- **`cliente_360`:** as 4 queries de agregação são baratas (FKs indexadas — `V23:23`, `V25:24`, `V26:27`),
  mas a busca por nome é `LIKE '%x%'` (seq scan, `CustomerRepository.java:37-40`) e o payload sem limite é o
  maior consumidor de tokens do módulo. Limitar retorno (últimas 10 + contagens).
- **`resumo_do_funil`** re-executa ~9-10 queries por pergunta (`DashboardService.java:44-73`) e **não há
  cache algum** no app (grep `@Cacheable`/`caffeine` → zero). Caffeine TTL 30-60s com **chave escopada
  completa** (senão vira vazamento cross-unit).
- **Infra:** Fly.io está em **1 vCPU / 1GB / heap ~256MB** (`fly.toml:17-21`), servlet MVC blocking. SSE
  segura threads Tomcat; usar `SseEmitter` com timeout explícito + executor dedicado e limitado (isola a IA
  do pool da API). Subir para 2GB/2vCPU junto com o launch (~$10-20/mês, irrelevante perto do custo de LLM).

## 🎯 Gaps de produto

- **Zero métricas de sucesso** para um módulo "fundamental" — o gap mais grave. Métrica-tese: **% de
  conversas que terminam em ação confirmada** (mede a cadeia leitura→ação) + retenção na semana 4 (mata o
  efeito novidade) + taxa de recusa/desambiguação (saúde do catálogo).
- **Onde está o valor real:** 5 das 8 tools ★ de leitura são "o dashboard falado" (filtros que a UI já tem).
  O valor genuíno está em `cliente_360` (agregação cross-entidade que a UI não faz), `navegar`, e **no
  encadeamento leitura→ação**. A tese explícita deveria ser: *o valor da v1 não está em nenhuma tool isolada,
  está no encadeamento leitura→ação* — e as métricas medem exatamente isso.
- **Alucinação no caminho de *leitura*** não está mitigada: o modelo parafraseia o JSON e pode transcrever
  um número errado que o usuário confia ("veio do sistema"). **Regra de arquitetura:** render determinístico
  — o front renderiza tabela/cards do JSON da tool, o modelo só narra por cima. Número na tela vem do JSON,
  nunca da boca do modelo.
- **LGPD:** CPF/placa/histórico de sinistro de associados saindo para provider externo = novo suboperador que
  os contratos com tenants provavelmente não preveem. Exige DPA + zero-retention + minimização (mascarar CPF)
  + flag de opt-in por tenant (padrão `whatsappEnabled` na Unit).
- **Rate limiting/quota por tenant:** inexistente hoje (nenhum bucket4j/resilience4j no `build.gradle.kts`).
  Chat com tool loop é amplificador de custo/DoS. Requisito de v1, não "Em aberto".
- **IDOR via draft:** montar o draft é um `findById` no backend — se usar `findById` puro em vez de finder
  escopado, um id de outro tenant (chutado ou induzido por prompt injection) vaza dados no chat. Regra de
  review: toda resolução ref→entidade usa `findByIdAndUnitId`/spec `inUnit + hasId` (+ `ownedBySeller` p/
  SELLER) — padrão que já existe em `QuotationService.java:241-245`. **Nunca `findById` puro.**
- **`ChatConversation`/`ChatMessage`:** ownership check (`findByIdAndUserIdAndTenantId` — senão SELLER lê
  conversa do MANAGER com respostas de tools MANAGER+ materializadas); retenção curta + job de purge; o
  histórico do associado citado numa conversa persiste fora do soft-delete do `Customer`.

## ✅ O que o doc acerta (manter)

Draft-and-confirm com commit pelo endpoint real; "system prompt não é fronteira de segurança"; catálogo
fechado (tool não registrada não existe nem para jailbreak); `cliente_360` devolvendo candidatos em vez de
escolher; recusar `converter_cotacao` se status ≠ APPROVED. O princípio "escopo nunca vem do modelo" está
**certo** — só o mecanismo citado (ThreadLocal) não o sustenta; o que sustenta (passagem explícita de
escopo) já existe na casa (domain events).

## Condições mínimas para sair do discovery

1. **Spike time-boxed (3-5 dias)** antes de qualquer compromisso: Spring AI 2.0 sobre o Boot 4.0.3 real +
   `resumo_do_funil` (leitura) + `converter_cotacao` (draft-and-confirm) + SSE ponta-a-ponta. **Critério de
   saída explícito:** `@PreAuthorize`/escopo funcionando dentro do tool execution em streaming (é onde
   frameworks novos escorregam — é o claim central do doc e precisa de prova). Se tropeçar, plano B (API
   direta) preserva o design.
2. Especificar o **ToolGateway** + `AiRequestScope` + resolução de unidade no doc — muda a estimativa que hoje
   assume "de graça".
3. Trilho de auditoria próprio de tool-calls (migration V46).
4. Promover rate-limit/teto de custo e a decisão LGPD do provider de "Em aberto" → requisito de v1.
5. **Cortes da v1:** `sinistros_travados` (dependência não resolvida), persistência longa de conversa
   (efêmera/TTL basta, evita a pergunta LGPD). **Adições:** contexto de rota atual na conversa, render
   determinístico de leitura, 3-4 métricas instrumentadas do dia 1.
6. Escrever o **eval set** (30-50 utterances → tool+params esperados) junto com o catálogo — torna "provider
   trocável" real e é teste de regressão barato agora.

> **Manutenção deste review:** esta seção foi verificada contra o código em 2026-07-11 (base: último commit
> `47247ca`, última migration V45). Referências `arquivo:linha` refletem esse estado — ao evoluir o discovery
> ou o código, revalidar as citações antes de confiar nelas.

---

# Recomendação de catálogo e guardrails — 2026-07-11 (verificado contra o código)

> 2ª rodada de análise multi-agente (Claude Fable 5), respondendo: **as tools estão boas? Que tools dariam
> mais resultado ao cliente? Como ser ambicioso em valor sem abrir mão de segurança/performance/isolamento?**
> Contexto: este módulo será **uma das chamadas de venda do produto**. Ancorada no código, com a descoberta
> de que o **módulo financeiro já está no main (PR #47)** — o que destrava as tools de maior valor.

## Tese de valor (o que separa isto de "ChatGPT no painel")

O catálogo atual otimiza para **cobertura do painel**; deveria otimizar para **os três números que decidem se
uma operadora mutualista sobrevive: sinistralidade, inadimplência e caixa**. A Star Next AI não é um chatbot —
é **o analista financeiro-atuarial que a operadora pequena nunca pôde contratar**: responde, em uma pergunta,
os KPIs existenciais do modelo associativista cruzando cotação + contrato + sinistro + financeiro (o que
nenhuma tela isolada mostra), e **transforma o número em ação confirmada na mesma conversa** — cobrança
registrada, cotação convertida, sinistro pago — sempre pelos endpoints, RBAC e auditoria que já protegem o
sistema. Um ChatGPT genérico sabe conversar; isto sabe **onde o rateio quebra**.

## Veredito das 8 tools ★ atuais

| Tool | Veredito | Motivo (verificado no código) |
|---|---|---|
| `resumo_do_funil` | **REBAIXAR** | É a home do painel (`DashboardService.java:44-73`). Vira insumo do `briefing_do_dia`, sai do pitch. |
| `cotacoes_a_expirar` | **MANTER** | Único filtro de leitura que a UI não dá pronto (janela sobre `Quotation.expiresAt`, `Quotation.java:70`) e carrega urgência. Exige índice V46. |
| `cotacoes_aguardando_conversao` | **FUNDIR** | Filtro `status=APPROVED` que a listagem já tem. Fundir com a anterior numa tool **`oportunidades`** (APPROVED paradas + a expirar, por urgência) — 1 tool, ½ das rodadas. |
| `sinistros_travados` | **CORTAR da v1** | `Sinistro` não tem timestamp de transição; derivar da auditoria é furado. Volta na 1.5 com coluna `status_changed_at` + backfill. |
| `cliente_360` | **MANTER + turbinar** | Única leitura cross-entidade. Embutir **posição financeira** do associado (`FinancialEntry`→`Contract`, `FinancialEntry.java:32-34`) — 360 sem financeiro é meio 360. |
| `converter_cotacao` | **MANTER (estrela)** | Ficou melhor com o PR #47: converter dispara `ContractCreationListener` **e** `ContractFinancialListener.java:39-61` (lança adesão + 1ª mensalidade na mesma tx). Demo: "confirmou → contrato nasceu → cobrança já lançada". |
| `avancar_status_sinistro` | **MANTER** | Alto valor emocional na demo; conecta com a narrativa de sinistralidade. `approvedAmount`/`paidAt` já existem. |
| `navegar` | **MANTER (coadjuvante)** | Lubrificante de demo. Rodar em Haiku. |

**Correção factual ao doc:** `contratos_a_vencer` (Fase 1.5) é **infactível no domínio atual** — `Contract` não
tem data de fim/renovação (só `startedAt`/`suspendedAt`/`cancelledAt`, `Contract.java:56-69`); contrato aqui é
aberto até suspensão/cancelamento. Substituir por `radar_de_risco` (abaixo).

## Tools que faltam — e que são o produto (ancoradas no módulo financeiro)

| Tool | Valor p/ cliente | Fonte no código | RBAC | Esforço |
|---|---|---|---|---|
| ★★ `indice_de_sinistralidade` | O KPI existencial do mutualismo (SINISTRO_PAGO / receita). Passou do teto → rateio quebra. Hoje sai em planilha, tarde demais. | Numerador: `sum(Sinistro.approvedAmount)` PAGO no período — nova `@Query` de 4 linhas em `SinistroRepository` (hoje só counts). Denominador: receita contratada (`Quotation.monthlyFee` dos ACTIVE). | OWNER/ADMIN/MANAGER | 2 agregações novas triviais |
| ★★ `saude_financeira` | "Quanto entrou, a receber, vencido?" numa frase — pergunta diária do dono. | **Reuso puro** de `FinancialEntryService.summary` (`:103-159`); `FinancialSummaryResponse` já tem `totalReceitas/aReceber/vencido`. **Zero query nova.** | gestão; SELLER escopado via `ownedBySellerViaContract` | ~0 |
| ★★ `inadimplentes` | "Quem está devendo?" → lista VENCIDO com contrato/associado/valor. O sistema já marca VENCIDO sozinho (`FinancialOverdueJob`). | Reuso de `FinancialEntryService.list` com `status=VENCIDO`. | gestão (ação = MANAGER+) | ~0 |
| ★ `registrar_pagamento` (escrita) | Fecha o loop da inadimplência: "a Maria pagou, registra" → draft → confirma → PAGO. | Reuso de `FinancialEntryService.updateStatus` (`:175-211`, já tem `validateStatusTransition` + evento). Endpoint MANAGER+ existe (`FinancialEntryController.java:109`). | OWNER/ADMIN/MANAGER | mínimo |
| ★ `radar_de_risco` (retenção) | Sinal de churn real: contrato ACTIVE + mensalidade VENCIDA, ou associado com sinistro NEGADO/parado. Não existe em concorrente. | Spec nova: `FinancialEntry` VENCIDO join contract ACTIVE + sinistros do customer. FKs indexadas. | MANAGER+ | baixo |
| ★ `briefing_do_dia` (composta) | "Como está a operadora hoje?" — funil + oportunidades + vencidos + sinistros num retorno. Antecipa a Fase 4 (proativo). 1 rodada = ¼ do custo de 4 tool-calls. | Composição de queries existentes + `summary`. | cada bloco respeita o papel | baixo |

Pré-lançamentos recomendados (não são tool, são backend que a IA vai contar): (1) `FinancialEntryType.SINISTRO_PAGO`
**existe no enum mas nada o gera** (grep confirma) — um `SinistroFinancialListener` (sinistro→PAGO gera despesa,
padrão `ContractFinancialListener`, ~1 dia via skill `star-event-listener`) faz o financeiro contar a história
completa e dá o numerador real da sinistralidade; (2) recorrência de mensalidade não existe (`ContractFinancialListener.java:28-30`
só gera a 1ª) — por isso o denominador da sinistralidade na v1 é **receita contratada**, não caixa. Exibir os
dois quando o job de faturamento existir.

## Catálogo v1 reorganizado — por RESULTADO, não por módulo do painel

**"Eu sei se estou saudável"** (onde o queixo cai): `briefing_do_dia` · `saude_financeira` · `indice_de_sinistralidade` · `inadimplentes`
**"Eu transformo resposta em dinheiro"** (leitura→ação): `oportunidades`→`converter_cotacao` · `inadimplentes`→`registrar_pagamento` · `avancar_status_sinistro`
**"Eu acho qualquer coisa em segundos"**: `cliente_360` (com posição financeira) · `navegar` (Haiku)

Das 10, **seis são reuso quase puro** de service existente; as novas são 3 agregações `@Query` curtas + 1 spec.
O trabalho pesado é o dos guardrails (abaixo), não do catálogo.

## Demo script matador (3 min · plateia = OWNER de operadora)

1. **"Como está a saúde da operadora esse mês?"** → `briefing_do_dia`: caixa, a receber, R$ X vencido, funil, sinistros abertos. *(4 telas numa resposta)*
2. **"E a minha sinistralidade?"** → `indice_de_sinistralidade`: "38% — R$ 41k pagos sobre R$ 108k de receita. Abaixo do seu teto de 65%." *(o momento — nenhum concorrente faz isso)*
3. **"Quem está devendo?"** → `inadimplentes`: 4 vencidas, por atraso, com nome e contrato.
4. **"O João pagou hoje, registra."** → `registrar_pagamento` (draft) → **gestor confirma** → "Registrado. Vencido caiu para R$ 3.200." *(prova o draft-and-confirm)*
5. **"Aproveita e converte a cotação da transportadora que vai expirar."** → `converter_cotacao` → confirma → **"Contrato 2026-0147 criado — adesão e 1ª mensalidade já lançadas."** *(uma ação, três módulos reagindo)*

Três dos cinco beats terminam em **ação confirmada** — a métrica-tese da 1ª rodada de review.

## Como ser ambicioso SEM abrir mão de segurança/isolamento (guardrails que escalam)

**Princípio:** nenhuma tool é responsável pela própria segurança. Ela mora num único ponto de passagem
obrigatório — o **ToolGateway** — e a 20ª tool herda os invariantes da 1ª por construção, não por disciplina.
A ambição fica no catálogo; a superfície de risco fica constante, do tamanho de um gateway.

- **`AiRequestScope` imutável** (`{tenantId, unitId, scopeKind, userId, role, sellerId}`) capturado **na thread do
  request**, antes de abrir o SSE, e passado às tools via `ToolContext` do Spring AI. Nunca ThreadLocal dentro
  de tool (ArchUnit proíbe o pacote `ai..` de importar `TenantContextHolder`/`SecurityContextHolder`).
- **`AiToolSpec` declarativo** por tool: `allowedRoles`, `supportedScopes` (UNIT/TENANT), `nature` (READ/DRAFT),
  `maxResultItems/Chars`, `timeout`. RBAC e escopo viram **dados auditáveis por grep**, não `if` espalhado. O
  mesmo `allowedRoles` filtra os chips do front.
- **Params-record sem identidade:** é erro de review um params ter `tenantId`/`unitId`/`sellerId`. Mapper estrito
  (`FAIL_ON_UNKNOWN_PROPERTIES`) mata prompt injection que tenta contrabandear escopo no JSON.
- **Pipeline do gateway** (uma vez, para todas): catálogo fechado → RBAC → escopo suportado → quota/custo →
  desserialização estrita + Bean Validation → execução com timeout sobre `EffectiveScope` → truncamento + PII
  minimizada → **auditoria síncrona de TODA invocação (inclusive DENIED/ERROR)** → fail-closed.
- **Tools agregadas (sinistralidade/inadimplência/caixa):** a agregação **é a query** (escopo no WHERE, como
  `FinancialEntryRepository.aggregateByUnit` já faz) — **nunca** `findAll().stream().filter().sum()` em memória.
  Um total somado errado é invisível ao usuário (ninguém reconhece "R$ 47.310" como número alheio), pior que um
  nome estranho. KPIs cross-entidade = composição de **escalares já escopados**, cada um de sua `@Query`.
- **Cache (Caffeine) com chave de escopo completo:** `scopeKind + tenantId + unitId + sellerId + período
  normalizado + versão`. Chave incompleta = vazamento cross-tenant intermitente e invisível em teste de 1 tenant.
  TTL curto (30-60s funil/inadimplência; 5min sinistralidade mensal) + `maximumSize` (OOM no heap de 256MB).
- **Tool proativa (briefing):** o caso mais perigoso — roda por scheduler, **sem request, sem usuário, sem
  ThreadLocal**. Tipo **separado e incompatível** `AiSystemScope` (não compila onde se espera usuário); iteração
  **explícita tenant×unit vinda do DB** (padrão `FinancialOverdueJob`), nunca do LLM; **um prompt = um escopo**
  (nunca batch de tenants — vetor de eco cross-tenant); LLM só narra JSON pré-escopado (ou template puro na v1);
  destinatário recebe só o que seu papel veria; **sem PII no corpo** (contagens + deep-link, não CPF/placa em
  e-mail/WhatsApp); opt-in por tenant (padrão `Unit.whatsappEnabled`); auditoria com `user_id` nulo + `trigger`.
- **Visão tenant (OWNER/ADMIN multi-unidade):** escolha de escopo **uma vez, fora do modelo** (toggle "Todas as
  unidades" visível só a OWNER/ADMIN); `tenantView=true` ⇒ `validateAccess` **+ papel ∈ {OWNER,ADMIN}**; congela
  em `scopeKind=TENANT`. Se a resposta precisa de quebra por unidade, **a query quebra** (`aggregateByTenantGroupedByUnit`),
  o modelo nunca itera unidades. Exige `aggregateByTenant*` + `DataScopeSpecs.inTenant`.

### ⚠️ Bug pré-existente no código (não no módulo de IA) — surfado pela análise

`DashboardController.java:43-47` + `DashboardService.java:53`: quando `unitId` é omitido, só se chama
`validateAccess(tenantId)` e **apenas SELLER é escopado** — então um **MANAGER de uma unidade recebe os agregados
do tenant inteiro (todas as unidades)** via ramo `else` (`countByTenantIdAndStatus`, `:87-90`). É escalonamento de
escopo em código já em produção. Corrigir junto (≈3 linhas: `unitId == null` ⇒ exigir OWNER/ADMIN) para o módulo
de IA não herdar o precedente.

## Checklist de aceite por tool nova (regra para a skill `star-multitenant-review`)

Toda tool — leitura, agregada, draft ou proativa — só entra passando **todos**: (1) registrada no gateway,
nunca direto no `ChatClient`; (2) params sem campo de identidade, com teto nas janelas; (3) `allowedRoles`
declarado + teste do menor papel não autorizado ⇒ recusa auditada; (4) todo acesso a dado escopado na fonte
(`findByIdAndUnitId`/`inUnit`/`@Query` com `unitId`|`tenantId` no WHERE; zero `findById(` puro); (5) agregação é
SQL, nunca em memória; (6) `supportedScopes` explícito + caminho de recusa testado; (7) resultado limitado + PII
minimizada; (8) sem ThreadLocal (ArchUnit); (9) cache com chave de escopo completo + teste de 2 escopos; (10)
**teste 2-tenants** (semear A e B com valores únicos; invocar como A; assert zero bytes de B — inclusive em somas);
(11) escrita = draft sempre (nunca commita; conversão via PUT status, não POST contrato); (12) consome quota.
Itens **2, 4, 5 e 10** são os que mantêm o vazamento em zero; 4/5/8 são mecanizáveis por grep/ArchUnit.

## Priorização

- **P0 (sair do spike):** `AiRequestScope` + `ToolGateway` + params-sem-identidade + finders escopados + teste 2-tenants. Sem isso, nenhuma tool entra — nem as "inofensivas".
- **P1 (antes do launch):** migration V46 (`ai_tool_invocation` com `unit_id` + `user_id` nullable; índice `quotations(unit_id, expires_at)`); quota por tenant/user; truncamento + limite de rodadas; correção do gate de visão tenant no `DashboardController`.
- **P2 (com as tools agregadas):** Caffeine com chave escopada; `aggregateByTenant*`; `DataScopeSpecs.inTenant`; `SinistroFinancialListener` (gerar `SINISTRO_PAGO`).
- **P3 (fase proativa):** `AiSystemScope` + `AiBriefingJob` template-first + `recipientResolver` + opt-in LGPD por tenant.

> **Manutenção desta seção:** verificada contra o código em 2026-07-11 (base `47247ca`, migration V45, módulo
> `financial` já no main via PR #47). Revalidar `arquivo:linha` ao evoluir o código.
