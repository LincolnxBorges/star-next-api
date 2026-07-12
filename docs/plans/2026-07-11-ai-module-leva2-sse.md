# Módulo de IA — Leva 2: `converter_cotacao` (draft) + ponte Spring AI + SSE ponta-a-ponta

> **Data:** 2026-07-11 · **Status:** PLANO (para acompanhar a leitura enquanto desenvolvo) · **Base:** fundação P0
> já na `main` (não commitada) · **Modelo de desenvolvimento:** Opus 4.8 implementa; análise/review por Fable 5.
> **Doc-mãe:** `docs/2026-07-11-ai-assistant-module.md` (discovery + 2 reviews Fable 5).

Este é um documento **vivo**: vou marcando `[x]` conforme concluo e anotando desvios. Se algo aqui divergir do
código durante a implementação, o código vence e eu atualizo o plano.

> **Revisão adversarial Fable 5 (2026-07-11, verificada no BYTECODE dos jars Spring AI 2.0.0):** a aposta central
> — `ToolContext` sobrevive ao streaming — **se confirma**: o loop de tools no Spring AI 2.0 mora no
> `ToolCallingAdvisor` (camada ChatClient, não no ChatModel), roda em `Schedulers.boundedElastic()`, e o
> `DefaultToolCallingManager` sempre chama `toolCallback.call(input, toolContext)` com o contexto vindo do objeto
> `Prompt` (não ThreadLocal). **Plano B provavelmente desnecessário.** Os pontos abaixo marcados **[Fable 5]**
> corrigem 4 bloqueadores achados no review (com destaque para um IDOR de leitura de SELLER no §4).

---

## 0. Objetivo e critério de saída (o que faz esta leva "terminar")

A fundação (Leva 1) provou o guardrail **isolado** (gateway + escopo + teste 2-tenants), mas ainda **sem LLM e
sem streaming**. Esta leva fecha o **spike do P0**: provar que o RBAC/escopo sobrevive **dentro da execução da
tool durante streaming SSE** — que é onde frameworks novos escorregam e é o claim central do módulo.

**Critério de saída (binário):**
1. Uma pergunta entra por um endpoint SSE, o modelo pede uma tool, o `ToolGateway` executa **sobre o
   `AiRequestScope` congelado** (lido do `ToolContext`, nunca ThreadLocal), e a resposta volta em streaming.
2. Um teste prova que, na thread onde a tool roda durante o stream, **o escopo correto chega** e uma tentativa
   cross-tenant é **negada e auditada** — sem depender de `TenantContextHolder`/`SecurityContextHolder`.
3. `converter_cotacao` (DRAFT) devolve uma **ação proposta** (não commita); o commit continua no PUT status já
   validado, confirmado pelo humano na UI.

Se o Spring AI 2.0 tropeçar em (1)/(2) → **plano B**: loop direto na API do Claude (~200-300 linhas) atrás da
mesma interface `AssistantRuntime`. O catálogo, o gateway e as tools **sobrevivem 100%** à troca — por isso a
ponte é fina e o provider fica atrás de interface.

---

## 1. O que já existe (não recriar)

Pacote `ai/` com: `AiRequestScope`/`EffectiveScope`/`ScopeKind`/`ToolNature`/`AiInvocationOutcome`; `AiToolSpec`
(RBAC+escopo declarativo); `AiTool` (interface); `AiToolRegistry` (catálogo fechado); `AiScopeFactory`
(captura+valida na thread do request, resolve sellerId); `AiToolAuditor` (síncrono, REQUIRES_NEW); `ToolGateway`
(pipeline fail-closed, executor dedicado + mapper estrito); tool `resumo_do_funil`. Migration `V46`. Testes:
`ToolGatewayTest`, `AiArchitectureTest`, `AiToolIsolationTest` — todos verdes.

**A ponte com o Spring AI ainda NÃO existe** — a fundação é framework-agnóstica de propósito. É o que esta leva
constrói.

---

## 2. Arquitetura da ponte Spring AI ↔ Gateway (o coração da leva)

O invariante: **nenhuma tool fala com o `ChatClient` direto; tudo passa pelo gateway.** Em vez de anotar métodos
com `@Tool` (que um autor poderia esquecer de rotear pelo gateway), cada `AiTool` do registry é embrulhado num
**`ToolCallback` gerado**, cujo `call(...)` só faz: ler o escopo do `ToolContext` → `gateway.invoke(...)`. Bypass
fica **impossível por construção**.

```
ChatClient.prompt(pergunta)
  .toolContext(Map.of(SCOPE_KEY, aiRequestScope))   // escopo congelado, NÃO vai pro modelo
  .toolCallbacks(gatewayCallbacks)                  // um por AiTool, todos passam pelo gateway
  .stream().content()                               // Flux<String> → SseEmitter
        │
        └─ modelo pede tool → GatewayToolCallback.call(rawJson, toolContext)
              ├─ scope = toolContext.getContext().get(SCOPE_KEY)   // ← chave da prova do spike
              └─ return gateway.invoke(scope, toolName, rawJson).payloadOrRefusal()
```

**Peças novas:**
- `GatewayToolCallback implements org.springframework.ai.tool.ToolCallback` — embrulha 1 `AiTool`.
  **[Fable 5]** o pacote correto é `org.springframework.ai.tool.ToolCallback` (não `.tool.callback`).
  - `getToolDefinition()`: nome + descrição de `AiToolSpec` + **input schema JSON gerado À MÃO do `paramsType()`**.
    **[Fable 5] Decisão fechada: schema à mão com `"additionalProperties": false`** (1-2 campos por tool). Motivo:
    o `JsonSchemaGenerator` do Spring AI usa **Jackson 3** (`tools.jackson`), mas o gateway desserializa com
    **Jackson 2 estrito** (`FAIL_ON_UNKNOWN_PROPERTIES`) — um schema gerado que divergir do record vira **loop de
    recusa**. Schema à mão garante que o que é anunciado ao modelo e o que o mapper aceita concordam byte a byte,
    e mantém o contrato auditável por grep (coerente com a filosofia do `AiToolSpec`).
  - `call(String toolInput, ToolContext ctx)` (override de 2 args — **é o que o manager sempre chama**): extrai
    `AiRequestScope` do ctx → `gateway.invoke(...)` → devolve `payloadJson` (SUCCESS) ou recusa curta (DENIED/ERROR).
    **Fail-closed:** se o ctx não tiver escopo → recusa. **[Fable 5]** nesse caminho **NÃO dá para auditar via
    `AiToolAuditor`** (ele exige `AiRequestScope`, e `tenant_id` é NOT NULL / `AiRequestScope` faz
    `requireNonNull(tenantId)`): usar **`log.error` estruturado** (não vale migration só para o caso "sem escopo").
  - `call(String toolInput)` (1 arg — **método abstrato/obrigatório**): **sempre recusa**. **[Fable 5]** o default
    de 2 args do Spring AI *descarta* o contexto e delega ao 1-arg; por isso o override de 2-args é obrigatório —
    esquecê-lo faz TUDO recusar (fail-closed, mas quebrado). Cobrir por teste.
- `AiToolCallbackFactory` — a partir de `AiToolRegistry.all()`, produz `List<ToolCallback>` para o ChatClient.
- `AssistantRuntime` (interface) + `SpringAiAssistantRuntime` (impl) — isola o provider. Método tipo
  `Flux<String> stream(AiRequestScope scope, String userMessage, List<PriorTurn> history)`.
- `AiSystemPrompt` — o system prompt guiado (persona operacional pt-BR, só age via tools, nunca inventa dado/id,
  nunca preenche escopo, escrita é sempre proposta a confirmar, recusa curta fora do catálogo). **Não é fronteira
  de segurança** (essa é a tool) — é UX.

**Modelo:** Sonnet no loop (`claude-sonnet-5`), prompt caching ligado. Haiku fica para `navegar` (fase posterior).

---

## 3. Passos ordenados (checklist)

- [x] **3.1 ✅ FEITO** Fiação Spring AI real. **[Fable 5 — refeito]** NÃO criar bean de `ChatModel` próprio: o
      `AnthropicChatAutoConfiguration` já cria o `anthropicChatModel` (`@ConditionalOnMissingBean`,
      `spring.ai.model.chat=anthropic` matchIfMissing). Ligar `spring.ai.chat.client.enabled=true`, manter o default
      vazio da api-key, e **gatear o próprio `SpringAiAssistantRuntime`/`AiChatController`** com condição
      empty-aware: `@ConditionalOnExpression("T(org.springframework.util.StringUtils).hasText('${spring.ai.anthropic.api-key:}')")`
      (sem chave → controller ausente → 404/chat escondido). ⚠️ `@ConditionalOnProperty("...api-key")` **casa com
      `""`** e seria inócuo — não usar.
- [x] **3.2 ✅ FEITO** `GatewayToolCallback` + `AiToolCallbackFactory` (todos os `AiTool` → callback embrulhado) +
      **input schema à mão** por tool (record→`additionalProperties:false`).
- [x] **3.3 ✅ FEITO** `AssistantRuntime` (interface do provider) + `SpringAiAssistantRuntime` (`@ConditionalOnExpression`
      empty-aware; ChatClient auto-configurado; `AiSystemPrompt.GUIDED`; injeta escopo + contador de rodadas no
      `toolContext`; retorna `Flux<String>`). Plano B descartado — provider fica atrás da interface mesmo assim.
- [x] **3.3b ✅ FEITO** Teto hard de rodadas de tool (=5) no `GatewayToolCallback` (contador `AtomicInteger` no
      `toolContext`, compartilhado por turno). Teste `GatewayToolCallbackTest` (5 passam, 6ª barrada sem tocar o gateway).
- [x] **3.4 ✅ FEITO** `converter_cotacao` (DRAFT) — `ConverterCotacaoTool` + `ConverterCotacaoParams` +
      `ConverterCotacaoResult` (draft_ready | cannot_convert). Carrega pelo caminho de Specification escopado
      (`inUnit + hasId [+ ownedBySeller p/ SELLER]`, `@Transactional(readOnly)` p/ LAZY customer/vehicle); recusa
      fora de APPROVED e expirada (espelha `updateStatus`). Nenhuma migration. Testes em `AiToolIsolationTest`:
      draft no escopo, recusa não-APPROVED, e **IDOR** (SELLER-colega não drafta cotação de outro → cannot_convert).
      Build all-green.
- [x] **3.5 ✅ FEITO** `AiChatController` (POST `/api/v1/tenants/{tenantId}/units/{unitId}/ai/chat`, SSE,
      `@ConditionalOnExpression` empty-aware, `@PreAuthorize` 4 roles). Captura o escopo via `AiScopeFactory` na thread
      do request (unit-scoped na v1; tenant-wide fica pra depois); `AiChatRequest` com `@NotBlank @Size(max=2000)`;
      **dispose da subscription** em `onTimeout`/`onCompletion`/`onError`. `SecurityConfig` já cobre (`.anyRequest().authenticated()`).
      Testes: `AiChatControllerTest` (fiação: captura+delega) + `AiAssistantRuntimeWiringTest` (@SpringBootTest com
      api-key setada + fake ChatModel `@Primary`: prova a montagem de PRODUÇÃO inteira — runtime bean → ChatClient
      auto → factory → GatewayToolCallback → gateway → tool real → loop em streaming completa).
- [x] **3.6 ✅ FEITO — CRITÉRIO DE SAÍDA ATINGIDO.** `AiToolIsolationTest`? não — `AiStreamingScopeSpikeTest`
      (@SpringBootTest, `ChatClient.Builder` auto-configurado + fake `ChatModel` `@Primary`, sem API real). 2 testes
      verdes: (a) tool executa em streaming vendo o escopo do tenant A do `ToolContext`, fora da thread do request,
      com `TenantContextHolder` **não herdado** (setei tenant B na thread do teste de propósito); (b) SELLER→tool
      MANAGER-only é negado sem executar. **Plano B DESCARTADO.** Peças de produção criadas: `AiToolContextKeys`,
      `GatewayToolCallback`.
      > **ARMADILHA (Fable 5, bytecode):** o `DefaultChatClientUtils` lê **`getOptions()`**, NÃO `getDefaultOptions()`.
      > Se `getOptions()` não devolver um `ToolCallingChatOptions`, os `toolCallbacks` são descartados EM SILÊNCIO e o
      > `ToolCallingAdvisor.adviseStream` desiste via `nextStream` (dois `instanceof ToolCallingChatOptions` em série:
      > na montagem do Prompt e no advisor). `internalToolExecutionEnabled` **não existe mais em 2.0** — o loop de
      > tools sempre roda quando as options são `ToolCallingChatOptions`. Em produção o `AnthropicChatModel` já
      > devolve `AnthropicChatOptions implements ToolCallingChatOptions` — logo o loop engata sozinho.
- [x] **3.7 ✅ FEITO** `./gradlew build` all-green + review duplo do diff. **`star-multitenant-review`**: 1 achado
      (AiChatController não validava o `tenantId` do path) → **corrigido** (`validateAccess(tenantId)` + asserção).
      **Review adversarial Fable 5** (verdito: arquitetura multi-tenant sólida, sem vazamento/IDOR/bypass):
      - 🔴 **SSE quebrava com token multi-linha** (framing) → **corrigido** (token JSON-encodado, `encodeToken` + teste).
      - 🔴 **Teto de rodadas não parava o loop de LLM** (só as tools) → **RESOLVIDO** (1º follow-up pós-review):
        `AiToolRoundLimitException` lançada pelo `GatewayToolCallback` no teto; o `SpringAiAssistantRuntime` monta o
        `ChatClient` (construtor de 5 args — SUBSTITUI o advisor default sem duplicar) com um `ToolCallingManager`
        cujo `DefaultToolExecutionExceptionProcessor.rethrowExceptions(List.of(AiToolRoundLimitException))` faz SÓ essa
        exceção abortar o loop (demais erros de tool seguem narrados). `alwaysThrow` default é false — daí o rethrow
        cirúrgico. Teste `AiToolRoundLimitTest` prova o abort: fake pede tool a cada volta (válvula em 30), o loop para
        em ~6. `AiAssistantRuntimeWiringTest` confirma que não duplicou o advisor.
      - 🟠 corrigidos: auditar recusa por teto · fail-closed ROUNDS · `handSchema` fail-fast p/ componente não-String ·
        finalização idempotente do emitter · truncamento JSON-safe no gateway.
      - 🟠 **DEFERIDOS (hardening, não bug — todas as 2 tools atuais são seguras):** impor `ToolNature` READ/DRAFT via
        tx `readOnly` no gateway ("antes da tool nº 3") · `statement_timeout` no datasource das tools.

---

## 4. `converter_cotacao` — tool DRAFT (a ação de dinheiro)

Ancorada no código real: `QuotationController` PUT `/{quotationId}/status`
(`@PreAuthorize hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')`) → `QuotationService.updateStatus`, que valida
`APPROVED → CONVERTED`; o contrato nasce via `ContractCreationListener` + `ContractFinancialListener` (adesão + 1ª
mensalidade na mesma tx).

> **[Fable 5 — BLOQUEADOR corrigido]** A versão anterior deste §4 dizia que `updateStatus` carrega via
> `findByIdAndUnitId` — **errado**. Ele usa `findQuotationScopedOrThrow` (`QuotationService.java:162→240-250`), que
> monta uma **Specification** `DataScopeSpecs.inUnit(unitId) + hasId(quotationId)` **e, para SELLER,
> `+ ownedBySeller(sellerId)`**. O helper `findByIdAndUnitId`/`findQuotationOrThrow` (`:230-233`) **NÃO** tem escopo
> de vendedor e, por ser derived query, não compõe `ownedBySeller`. Seguir o plano antigo à letra criaria um
> **IDOR de leitura**: um SELLER draftaria a conversão de uma cotação de OUTRO vendedor da mesma unidade e receberia
> `customerName`/`vehiclePlate`/`monthlyFee` — dados que o `GET /{id}` negaria a ele (`getById` aplica
> `ownedBySeller`, `:155-157`). O commit seria barrado, mas **o vazamento de leitura já teria ocorrido no draft.**

- **Spec:** `allowedRoles = {OWNER,ADMIN,MANAGER,SELLER}` (espelha o endpoint), `supportedScopes = {UNIT}`
  (converter é ato de unidade), `nature = DRAFT`.
- **Params (sem identidade):** `record ConverterCotacaoParams(String quotationId)` — o modelo resolve o id a
  partir do contexto da conversa; **nunca** recebe tenant/unit.
- **Execução (LEITURA + validação, zero commit):**
  1. **[Fable 5]** Carrega pelo **mesmo caminho de Specification do service**:
     `quotationRepository.findOne(inUnit(scope.unitId()) + hasId(uuid) [+ ownedBySeller(scope.sellerId()) quando
     `scope.isSellerScoped()`])`. O `EffectiveScope` já carrega `sellerId` e o `ResumoDoFunilTool.java:69` já usa
     `scope.isSellerScoped()`. **Nunca `findById` nem `findByIdAndUnitId` puros.**
  2. Se não achar → recusa ("não encontrei essa cotação"). *(SELLER pedindo a de outro cai aqui.)*
  3. Se `status != APPROVED` → recusa e **explica** ("só cotações aprovadas podem virar contrato").
  4. **[Fable 5]** Se `expiresAt` já passou → recusa. O `updateStatus` também barra cotação **expirada** para
     CONVERTED (`QuotationService.java:166-171`); sem isso o draft proporia algo que o PUT rejeita com 400 (quebra
     "o draft espelha o commit").
  5. Devolve **ação proposta** (draft): `{ action: "convert_quotation", quotationId, customerName,
     vehiclePlate, monthlyFee, adesao, confirmVia: "ChangeQuotationStatusDialog" }`.
- **Commit:** o front renderiza o `ChangeQuotationStatusDialog` já em CONVERTED; o humano confirma → PUT status
  no endpoint de sempre. **O LLM não commita.** Alucinação de id vira, no pior caso, um dialog errado que o
  humano fecha — nunca dado gravado.
- **Correção do doc antigo:** NÃO é "POST de contrato + FormSheet" (não existe POST de contrato). É PUT status.

---

## 5. Endpoint SSE + captura de escopo

- `AiChatController` (`api/`), rota namespaced `/api/v1/tenants/{tenantId}/units/{unitId}/ai/chat` (ou
  `.../ai/chat/stream`), `@PreAuthorize hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')`.
- **Captura na thread do request (antes de abrir o stream):** `@AuthenticationPrincipal CustomUserDetails` +
  `unitId` do path + flag `tenantWide` (query, default false) → `aiScopeFactory.capture(user, unitId, tenantWide)`
  → `AiRequestScope` congelado. `tenantAccessValidator` já roda dentro do factory.
- **Transporte:** `SseEmitter` com **timeout explícito** + **executor dedicado** (isola do pool do Tomcat; o heap
  é 256MB, SSE segura threads). Assina o `Flux<String>` do `AssistantRuntime` (nunca `.block()` — só `subscribe`
  com callbacks + `emitter.complete/completeWithError`), emite delta-a-delta; ao fim, um evento estruturado com as
  **ações propostas** (drafts) para o front renderizar de forma determinística.
- **[Fable 5] Dispose no disconnect:** guardar a `Disposable` da subscription e **dispô-la em `emitter.onTimeout`
  e `onCompletion`** — cliente que some não pode deixar o loop de tools rodando e gastando Anthropic.
- **[Fable 5] Limites de entrada nesta leva (Bean Validation no body):** `@Size` no `message` e teto de itens/chars
  no `history`. Somado ao teto de rodadas (3.3b), fecha o vetor de custo/DoS antes da quota por tenant (P1).
- **Render determinístico:** número/tabela vêm do JSON da tool (evento próprio), o texto do modelo só narra por
  cima. (Regra de arquitetura da 1ª review.)
- **Body:** `{ message, history? }`. Conversa **efêmera** nesta leva (ver decisão D1).

---

## 6. Teste de saída do spike (sem gastar API real)

O ponto: provar o streaming+escopo **sem** depender da Anthropic. **[Fable 5 — verificado no bytecode]** No Spring
AI 2.0 o loop de tools NÃO está no ChatModel — está no `ToolCallingAdvisor` (camada ChatClient), que roda em
`Schedulers.boundedElastic()` e cujo `DefaultToolCallingManager` sempre chama `call(input, toolContext)`. Logo, um
fake ChatModel dirigido por um **`ChatClient` real** exercita o loop de verdade (em 1.x seria circular; em 2.0 não).

**Requisitos que tornam o teste honesto (senão vira teatro):**
1. Fake `ChatModel` **sem loop de tools próprio** — só devolve um `ChatResponse` com tool-call e, na 2ª chamada, a
   resposta final. **Não** chamar o `DefaultToolCallingManager` direto.
2. Fluxo pelo `ChatClient.prompt().toolContext(Map.of(SCOPE_KEY, scopeA, ROUNDS_KEY, counter)).toolCallbacks(...)
   .stream()` **real** — garantir que o `ToolCallingAdvisor` está auto-registrado
   (`spring.ai.chat.client.tool-calling.enabled=true`, default); montar o ChatClient "na mão" sem o advisor faz
   tool nenhuma executar e o teste **passa vazio**.
3. **Asserts na thread da tool** (via `GatewayToolCallback`/`AiTool` instrumentado): nome da thread ∈
   `boundedElastic-*` (≠ thread do teste), `TenantContextHolder.getCurrentTenant()` **null**, escopo == tenant A.
4. `spikeCrossTenantNegadoEmStreaming`: escopo SELLER pedindo tool MANAGER-only → `DENIED` auditado, modelo recebe
   recusa, nada vaza.
5. `sellerNaoDraftaCotacaoDeOutro` (**[Fable 5]** cobre o IDOR do §4): SELLER-A drafta cotação do SELLER-B na mesma
   unidade → "não encontrei". (@SpringBootTest, seeding igual ao `AiToolIsolationTest`.)
- (reuso) `AiToolIsolationTest` continua cobrindo o zero-leak a nível de dados.

**Risco residual que o mock NÃO cobre (declarado, não escondido):** a agregação SSE dos blocos `tool_use` do
`AnthropicChatModel` real — que em 2.0 embrulha o **SDK Java oficial** (`com.anthropic.client.AnthropicClient`),
código novo. Ou aceitamos esse residual por escrito, ou um **smoke real gravado** vira critério (ver D2 — decisão
consciente, não default). Se o fake+streaming não expuser o `ToolContext` na thread da tool → sinal do plano B
(loop direto, mesma interface) — mas o bytecode diz que **vai expor**.

---

## 7. Fora de escopo desta leva (fica para P1)

Quota **por tenant/user** · truncamento fino do payload (hoje corta string; virar corte seguro de JSON) · catálogo
v1 completo (10 tools) · eval set (30-50 utterances) · persistência de conversa · métricas do dia 1.
`sinistros_travados` segue **cortada** (falta `status_changed_at`).

> **[Fable 5] Movido para DENTRO desta leva** (não é mais "fora de escopo"): **teto hard de rodadas de tool** (3.3b)
> + **limites de `message`/`history`** (§5). Um endpoint SSE com loop de tool sem teto, aberto às 4 roles e com
> `history` livre do cliente, é amplificador de custo/DoS — e o Spring AI 2.0 **não** oferece max-iterations. Quota
> por tenant continua P1, mas o teto hard entra agora.

---

## 8. Gotchas / riscos (não repetir enganos)

- **Streaming roda tool em thread do Reactor** — `TenantContextHolder`/`SecurityContext` estão vazios lá. Por isso
  o escopo viaja no `ToolContext`. O ArchUnit já proíbe o pacote `ai..` de tocar os holders; a ponte respeita.
- **`toolContext` em streaming:** confirmar na implementação que o Spring AI 2.0 propaga o `toolContext` do
  `.stream()` até o `ToolCallback.call(input, ctx)`. Se só propagar no `.call()` (não-stream), é gatilho do plano B.
- **Geração de schema do params:** se `JsonSchemaGenerator` do Spring AI brigar com records/Java 25, gero o schema
  à mão (poucos campos por tool).
- **App sem chave:** manter o `ChatModel`/`ChatClient` atrás de `@ConditionalOnProperty` para `bootRun`/CI subirem
  sem `ANTHROPIC_API_KEY` (a fundação já sobe; não regredir isso).
- **SSE + heap 256MB:** timeout no emitter + executor limitado; subir Fly.io para 2GB/2vCPU só junto do launch.
- **IDOR no draft:** `converter_cotacao` carrega SEMPRE por Specification escopada (inUnit + hasId + ownedBySeller
  p/ SELLER), nunca `findById`/`findByIdAndUnitId` puros (§4).
- **[Fable 5] Sonnet 5 rejeita sampling params:** o modelo devolve **400** para `temperature`/`top_p`/`top_k`
  não-default. O Spring AI 2.0 não injeta default de temperature (campos null), mas **nunca** setar
  `spring.ai.anthropic.chat.options.temperature/top-p/top-k` — derruba o endpoint.
- **[Fable 5] `ToolCallingAdvisor` recursa sem limite** e o auto-config do Anthropic é `matchIfMissing`
  (`spring.ai.model.chat=anthropic`) + `@ConditionalOnMissingBean` — não tente controlar a existência do ChatModel
  por propriedade; gateie o runtime/controller (§3.1).

---

## 9. Decisões em aberto (com recomendação — me diga se discorda)

- **D1 — Persistência de conversa:** *Recomendo* **stateless nesta leva** (o cliente manda `history`), persistência
  (`ChatConversation`/`ChatMessage` + TTL/purge) só na P1. Evita a pergunta LGPD de transcript agora.
- **D2 — Smoke real vs. mock:** *Recomendo* fechar o spike com **mock ChatModel** (determinístico, sem custo). Um
  smoke real contra a Anthropic é opcional e só se você fornecer `ANTHROPIC_API_KEY` num `.env` local.
- **D3 — Escopo de `converter_cotacao`:** *Recomendo* `supportedScopes={UNIT}` (converter é ato de unidade). OWNER
  em visão TENANT que peça converter → recusa pedindo escolher a unidade. Simplifica e evita ambiguidade.
- **D4 — Uma tool a mais "de graça"?** `oportunidades` (APPROVED paradas + a expirar) exige índice
  `quotations(unit_id, expires_at)` (migration) — *recomendo* deixar para P1 e manter esta leva enxuta no spike.

---

## 10. Onde o Fable 5 entra (honrando a preferência de análise)

- **Antes de implementar:** ✅ **FEITO** — review adversarial Fable 5 deste plano rodado em 2026-07-11 (decompilou
  os jars Spring AI 2.0.0). 4 bloqueadores + correções factuais **já incorporados acima** (marcados **[Fable 5]**).
  A aposta central (ToolContext no streaming) foi **confirmada no bytecode**.
- **Ao fim da leva:** o diff passa pela skill `star-multitenant-review` e por um review **Fable 5** focado em
  vazamento de escopo no streaming e no draft — antes de considerar a leva fechada.
- Eu (Opus 4.8) implemento e conduzo; **Fable 5 audita**. Se você preferir outra divisão, é só dizer.
