# F0 — Eventos SSE estruturados (pré-requisito de backend do frontend do módulo de IA)

> **Tipo:** plano de implementação (backend). **Escopo:** SÓ transporte — expor pelo SSE os payloads estruturados
> que as tools já produzem. **NÃO** muda tools, gateway, RBAC, escopo, auditoria nem o catálogo.
> **Contexto:** ver `docs/ai-assistant-module.md` §4 (o gap) e §6 (os shapes). Esta spec é o "como" da F0.
> **Estado:** ✅ **IMPLEMENTADO** em 2026-07-19, na branch do módulo (`feat/ai-assistant-module`). Build all-green.
> Desvio único vs. a spec: o teste de controller virou `ai/api/AiChatSseMappingTest` (a `ResponseBodyEmitter.Handler`
> do Spring é package-private, então o mapeamento é testado direto em `AiChatController.sendEvent` com o emitter
> mockado, e não via subscrição ponta-a-ponta).

---

## 1. Problema (recapitulando o gap)

Hoje o `SpringAiAssistantRuntime.stream(...)` devolve `Flux<String>` = **só os tokens de narração** do modelo
(`.stream().content()`). Os **payloads estruturados das tools** (`FunnelResult`, os `Draft`, o `NavegarResult`…)
são produzidos dentro do `ToolGateway`, entregues **ao modelo** e **à auditoria** — mas **não** ao cliente.

Logo o front recebe apenas texto e **não consegue** renderizar cards determinísticos, abrir dialogs de confirmação
pré-preenchidos, nem navegar. F0 fecha isso **sem** tocar na lógica das tools: o payload que o gateway já serializa
(`ToolResult.payloadJson`) passa a **também** ser emitido pelo SSE, como um evento nomeado.

**Invariante de segurança preservada:** o `payloadJson` é o **resultado já escopado** da tool (rodou sob o
`EffectiveScope` do solicitante). É exatamente o dado que o modelo já ia narrar — só que estruturado. **Nenhum dado
novo é exposto**; nada cross-tenant. F0 é transporte, não autorização.

---

## 2. Contrato de wire (novo)

O SSE passa a emitir **eventos nomeados** (campo `event:` do SSE). Três tipos na v1:

```
event: token
data: "Seu funil "

event: token
data: "essa semana:"

event: tool
data: {"tool":"resumo_do_funil","nature":"READ","payload":{"period":"semana","total":12,"byStatus":{"PENDING":5,"CONVERTED":3},"conversionRate":25.0}}

event: token
data: " são **12 cotações**…"

event: done
data: {"conversationId":"c-8f3a..."}
```

- **`event: token`** — um chunk de narração em markdown. `data` = **string JSON** (como hoje; `JSON.parse` e concatene).
- **`event: tool`** — o resultado estruturado de UMA invocação de tool bem-sucedida. `data` = objeto JSON
  `{ tool, nature, payload }`:
  - `tool` — nome do catálogo (ex.: `"converter_cotacao"`); o front roteia o render por ele.
  - `nature` — `"READ"` | `"DRAFT"` (dica de render; READ→card, DRAFT→CTA de confirmação).
  - `payload` — o **JSON do result da tool, verbatim** (os shapes de `docs/ai-assistant-module.md` §6).
- **`event: done`** — fim do turno. `data` = `{ conversationId }` (ecoa o id da conversa; útil p/ o front fixar a conversa).

**Um único tipo `tool`** (não `tool_result`/`draft`/`navigate` separados): o front tem um **registry `tool → renderer`**;
o renderer de um DRAFT abre o `confirmVia`, o de `navegar` navega, os de READ desenham cards. Unificado = novas tools
não exigem novo tipo de evento. *(Isto substitui a lista ilustrativa de 4 eventos do §4 da doc de referência.)*

**O que NÃO vira evento `tool` na v1:** invocações `DENIED`/`ERROR` (quota estourada, timeout, recusa) **não** emitem
`event: tool` — o modelo **narra** a recusa em texto (mantém a UX guiada). *(Opcional futuro: `event: notice` para o
front reagir a quota/erro com banner — fora do escopo da v1.)*

**Payload truncado:** o gateway já trunca payloads grandes para `{"truncated":true,"note":"…"}`. Esse sentinela chega
como `payload` — o renderer deve tratar `payload.truncated === true` (mostrar dica de refinar, não um card quebrado).

---

## 3. Desenho backend

Estratégia: o runtime passa a devolver **um único stream tipado** `Flux<AiSseEvent>` que **mescla** (a) os tokens de
texto e (b) os eventos de tool empurrados de dentro do loop de tool-calling. O `Flux.merge` do Reactor **serializa o
onNext** para o assinante único (o controller) — então a escrita no `SseEmitter` sai de **uma thread só**, sem lock,
sem corrupção de framing, mesmo com a tool rodando noutra thread.

```
                    ┌────────────────────────── SpringAiAssistantRuntime.stream ──────────────────────────┐
                    │                                                                                       │
 tokens (Reactor)   │  chatClient…stream().content().map(TokenEvent::new)                                   │
                    │        │  .doOnComplete → append histórico + toolSink.tryEmitComplete()               │
                    │        ▼                                                                               │
                    │   Flux.merge( ───────────────┐                                                         │
 tool loop (outra   │                              ├─▶  Flux<AiSseEvent> ──▶ .concatWith(DoneEvent) ─────────┼──▶ controller
 thread) empurra    │   toolSink.asFlux() ─────────┘                                                         │     .subscribe(send)
 via ToolContext ───┼─▶ Sinks.Many<ToolEvent>  ◀── GatewayToolCallback (só em SUCCESS)                       │
                    └───────────────────────────────────────────────────────────────────────────────────────┘
```

### 3.1 Tipo do evento (`ai/application/AiSseEvent.java`, novo)

```java
public sealed interface AiSseEvent permits AiSseEvent.Token, AiSseEvent.Tool, AiSseEvent.Done {
    String name();   // nome do evento SSE: "token" | "tool" | "done"
    String data();   // corpo já serializado (string JSON) — o controller manda cru, sem re-serializar

    record Token(String text) implements AiSseEvent {
        public String name() { return "token"; }
        public String data() { return AiChatController.encodeToken(text); } // reusa o encode existente
    }
    record Tool(String tool, ToolNature nature, String payloadJson) implements AiSseEvent {
        public String name() { return "tool"; }
        public String data() {   // monta {tool,nature,payload:<verbatim>} — payloadJson embutido cru, sem double-encode
            return "{\"tool\":\"" + tool + "\",\"nature\":\"" + nature + "\",\"payload\":" + payloadJson + "}";
        }
    }
    record Done(String conversationId) implements AiSseEvent {
        public String name() { return "done"; }
        public String data() { /* {"conversationId": <id|null>} — usar o mapper, id pode ser null */ }
    }
}
```
> `payloadJson` é embutido **verbatim** (não re-serializar): é JSON válido vindo do `aiStrictObjectMapper`.
> `tool` é um identificador do catálogo `[a-z_]+` (sem aspas a escapar); ainda assim, montar o envelope com o mapper
> é aceitável — a micro-otimização de concatenar é opcional.

### 3.2 Nova chave de ToolContext (`AiToolContextKeys`)

```java
/** Emissor de eventos estruturados de tool para o SSE (thread-safe via Sinks). Ausente ⇒ tool não emite (ex.: eval/testes). */
public static final String EVENT_SINK = "ai.event.sink";
```
Interface funcional dedicada (evita cast de `Consumer` cru):
```java
@FunctionalInterface public interface AiToolEventEmitter { void emit(AiSseEvent.Tool event); }
```

### 3.3 `SpringAiAssistantRuntime.stream` → `Flux<AiSseEvent>`

```java
public Flux<AiSseEvent> stream(AiRequestScope scope, String conversationId, String userMessage) {
    Sinks.Many<AiSseEvent> toolSink = Sinks.many().unicast().onBackpressureBuffer();
    AiToolEventEmitter emitter = e -> toolSink.emitNext(e, Sinks.EmitFailureHandler.busyLooping(Duration.ofMillis(50)));

    Map<String,Object> toolContext = new HashMap<>();
    toolContext.put(AiToolContextKeys.SCOPE, scope);
    toolContext.put(AiToolContextKeys.ROUNDS, new AtomicInteger());
    toolContext.put(AiToolContextKeys.EVENT_SINK, emitter);

    List<Message> history = toMessages(conversationStore.history(scope, conversationId));
    StringBuilder buf = new StringBuilder();

    Flux<AiSseEvent> tokens = chatClient.prompt()
            .system(AiSystemPrompt.GUIDED).messages(history).user(userMessage)
            .toolContext(toolContext).toolCallbacks(callbackFactory.callbacks())
            .stream().content()
            .doOnNext(buf::append)
            .<AiSseEvent>map(AiSseEvent.Token::new)
            .doOnComplete(() -> { conversationStore.append(scope, conversationId, userMessage, buf.toString());
                                  toolSink.tryEmitComplete(); })
            .doOnError(toolSink::tryEmitError);

    return Flux.merge(toolSink.asFlux(), tokens)
            .concatWith(Flux.just(new AiSseEvent.Done(conversationId)));
}
```
Notas:
- `Flux.merge(...)` completa quando **ambas** as fontes completam; por isso `tokens.doOnComplete` **completa o
  toolSink**. Aí o `concatWith(Done)` emite o `done` no fim. Em erro, `toolSink.tryEmitError` propaga (o freio de
  rodadas — `AiToolRoundLimitException` — continua abortando por aqui).
- `busyLooping(50ms)` cobre a rara janela de contenção no `emitNext`; na prática as tools rodam **sequencialmente**
  no loop do Spring AI, então não há dois `emit` concorrentes.
- A persistência de histórico continua no `doOnComplete` do texto (inalterado).

### 3.4 `GatewayToolCallback.call` — emitir no SUCCESS

Logo antes de `return result.payloadJson();` (só no caminho de sucesso):
```java
if (result.isSuccess()) {
    if (context.get(AiToolContextKeys.EVENT_SINK) instanceof AiToolEventEmitter sink) {
        sink.emit(new AiSseEvent.Tool(tool.spec().name(), tool.spec().nature(), result.payloadJson()));
    }
    return result.payloadJson();
}
```
- **Ausência do sink = no-op** (eval harness, testes, chamadas não-SSE não quebram).
- Emite **antes** de devolver ao modelo → o `event: tool` chega ao front **na ordem** em que a tool foi chamada
  (entre os tokens de narração), que é o que dá o efeito "card inline".
- DENIED/ERROR seguem sem emitir (o `if (result.isSuccess())` já os exclui; ver §2).

### 3.5 `AiChatController` — mapear `AiSseEvent` → SSE nomeado

```java
Disposable subscription = assistantRuntime.stream(scope, request.conversationId(), request.message())
    .subscribe(
        event -> sendEvent(emitter, event, finished),   // event.name()/event.data()
        error -> finishOnce(finished, () -> emitter.completeWithError(error)),
        () -> finishOnce(finished, emitter::complete));

private void sendEvent(SseEmitter emitter, AiSseEvent e, AtomicBoolean finished) {
    if (finished.get()) return;                          // não escreve após fim (timeout/erro tardio)
    try {
        emitter.send(SseEmitter.event().name(e.name()).data(e.data(), MediaType.TEXT_PLAIN));
    } catch (Exception ex) { finishOnce(finished, () -> emitter.completeWithError(ex)); }
}
```
- `data(e.data(), MediaType.TEXT_PLAIN)` → o Spring **não** re-serializa (o `data()` já é JSON pronto).
- `onTimeout`/`onCompletion`/`onError` e o `finishOnce` idempotente **permanecem** como hoje (corrida timeout×erro×complete).
- O `encodeToken` estático **fica** (reusado por `AiSseEvent.Token.data()`).

---

## 4. Concorrência & ciclo de vida (garantias)

- **Escrita single-thread no emitter:** `Flux.merge` respeita o contrato Reactive Streams — `onNext` **nunca** é
  concorrente para o assinante único. Logo o `emitter.send(...)` sai de uma thread por vez, sem lock, sem framing corrompido.
- **Emissão da tool noutra thread:** vai para o `Sinks.Many` (buffer), drenado pelo merge — não escreve no emitter direto.
- **Fim idempotente:** `finishOnce` + o guard `if (finished.get())` no `sendEvent` evitam `IllegalStateException` de
  um `event: tool` que chegue **após** timeout/disconnect.
- **Cancelamento/disconnect:** `emitter.onTimeout/onError/onCompletion → subscription.dispose()` (como hoje) cancela o
  merge → cancela o stream do modelo → para o loop de tools e o custo.
- **Backpressure:** `onBackpressureBuffer` no sink + o buffer do `SseEmitter`; irrelevante no volume de chat.

---

## 5. Mudanças por arquivo (checklist de implementação)

| Arquivo | Mudança |
|---|---|
| `ai/application/AiSseEvent.java` | **novo** — sealed `Token`/`Tool`/`Done`. |
| `ai/application/AiToolContextKeys.java` | + `EVENT_SINK`. |
| `ai/application/AiToolEventEmitter.java` | **novo** — interface funcional `emit(AiSseEvent.Tool)`. |
| `ai/application/AssistantRuntime.java` | assinatura `stream(...)` → `Flux<AiSseEvent>`. |
| `ai/infrastructure/SpringAiAssistantRuntime.java` | monta o sink, injeta no toolContext, mescla tokens+tool, `concatWith(Done)`. |
| `ai/application/GatewayToolCallback.java` | emite `AiSseEvent.Tool` no `isSuccess()` (no-op se sink ausente). |
| `ai/api/AiChatController.java` | subscribe do `Flux<AiSseEvent>` → SSE nomeado (`name()/data()`); mantém `finishOnce`/dispose. |
| `docs/ai-assistant-module.md` | §4/§11: atualizar p/ o contrato final (token/tool/done unificado). |

Sem migration, sem mudança de schema, sem novas dependências (Reactor já está no classpath).

---

## 6. Testes

- **Runtime (unit, fake ChatModel `@Primary`)** — reusar o padrão de `AiStreamingScopeSpikeTest`/
  `AiAssistantRuntimeWiringTest`: um fake que emite tokens **e** um `tool_use` (uma tool real, ex.: `resumo_do_funil`
  com dados semeados). Assertar que o `Flux<AiSseEvent>` emite, **em ordem**: `Token`(s) → `Tool`(tool=..., payload
  não-vazio, nature=READ) → `Done`(conversationId). E que o histórico foi persistido no complete.
- **GatewayToolCallback (unit)** — com um `EVENT_SINK` fake no toolContext: SUCCESS emite `Tool`; DENIED/ERROR **não**
  emitem; sink ausente = no-op sem NPE.
- **Controller (unit, mock runtime)** — `runtime.stream(...)` devolve um `Flux.just(Token, Tool, Done)`; verificar que
  o controller escreve 3 eventos SSE nomeados e completa; e que um evento após `finished` é ignorado.
- **Ajustar os testes existentes** que hoje assumem `Flux<String>`:
  - `AiChatControllerTest` — passa a esperar `Flux<AiSseEvent>` e eventos nomeados.
  - `AiToolRoundLimitTest` — o throw de `AiToolRoundLimitException` deve continuar propagando pelo `Flux<AiSseEvent>`
    (via `tokens.doOnError → toolSink.tryEmitError`); ajustar o `blockLast`.
  - `AiAssistantRuntimeWiringTest` / `AiEvalHarnessTest` — extrair a narração dos `Token` (filtrar `instanceof Token`)
    em vez de `content()`. O eval segue lendo o roteamento pela **audit table** (inalterado).

---

## 7. Edge cases a cobrir

- Turno **sem** tool (só conversa) → só `Token`s + `Done`. Front: mensagem de texto pura.
- Turno com **várias** tools → vários `Tool` intercalados com `Token`s, na ordem de chamada. Front: timeline mista.
- **DRAFT** → um `Tool` com `payload.status = "draft_ready"` + `draft.confirmVia`. Front abre o dialog; ao confirmar,
  chama o `PUT …/status` de sempre (F3). Se `status = "cannot_x"`, **não** há draft — o modelo narra o `reason`
  (nesse caso o gateway ainda foi SUCCESS? **sim** — a tool devolveu um result "cannot_x" com outcome SUCCESS; logo
  **haverá** `event: tool` com `payload.status="cannot_convert"`. O renderer de DRAFT deve tratar os dois status).
- **Payload truncado** (`{"truncated":true}`) → renderer mostra dica de refinar.
- `conversationId` nulo → `Done.data = {"conversationId":null}`; front trata (segue single-turn).
- Disconnect no meio → dispose; nenhum evento após o fim (guard).

> Observação importante sobre DRAFT/`cannot_x`: as tools DRAFT devolvem `cannot_x` como **resultado de sucesso**
> (o gateway auditou SUCCESS). Então o front recebe `event: tool` inclusive na recusa de negócio — e o renderer
> decide (abrir dialog se `draft_ready`, ou só deixar a narração explicar se `cannot_x`). Confirmar esse comportamento
> ao testar (é o esperado; não é bug).

---

## 8. Consumo no front (nota de integração)

O endpoint é **POST + SSE** (tem corpo), então o `EventSource` nativo do browser (só GET) **não serve**. O front
lê o corpo como stream (`fetch` + `ReadableStream`/`TextDecoder`) e **parseia os frames SSE à mão**, agora olhando o
campo **`event:`** para rotear:

```
для cada frame:  linhas "event: <name>" e "data: <payload>"
  name === "token" → JSON.parse(data) → append markdown
  name === "tool"  → obj = JSON.parse(data); registry[obj.tool].render(obj.payload, obj.nature)
  name === "done"  → obj = JSON.parse(data); fixar obj.conversationId; encerrar
```

---

## 9. Esforço & risco

- **Esforço:** ~1 dia (1 tipo novo + interface, runtime com Sinks/merge, 1 emissão no callback, controller mapeando,
  ~4 testes ajustados + 3 novos).
- **Risco:** baixo/localizado — não toca tools, gateway-pipeline, RBAC, escopo nem auditoria. O ponto de atenção é a
  mescla Reactor (Sinks + merge + complete do sink no complete do texto); coberto por teste de runtime com fake model.
- **Dependências:** nenhuma nova (Reactor já presente). Sem migration.

**Recomendação:** implementar com o mesmo padrão da casa (Opus implementa, Fable audita a mescla Reactor + a garantia
de ordem/serialização + o no-op sem sink). Depois disso o front destrava F2–F4.
