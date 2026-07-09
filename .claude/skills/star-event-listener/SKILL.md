---
name: star-event-listener
description: Cria um listener de ApplicationEvent no backend Star Next (Spring Boot 4) para reagir a uma mudança de status/estado de domínio, em um de dois modos — síncrono (auditoria, mesmo padrão de AuditLogListener) ou assíncrono (notificação e-mail/WhatsApp via NotificationService, com @Async("notificationExecutor")). Use quando o pedido for adicionar um efeito colateral a um evento de domínio já publicado (ex: `<X>StatusChangedEvent`), sem acoplá-lo ao service.
---

# Star Event Listener

Cria (ou estende) um **listener** que consome um `ApplicationEvent` de domínio já publicado e executa
um efeito colateral, mantendo o service desacoplado. É o par lógico da `star-status-transition-service`.

Dois modos, escolha conforme o efeito:

- **`sync`** — efeito que precisa do contexto de segurança/transação da requisição. Padrão de
  `AuditLogListener`: `@EventListener` puro (sem `@Async`), roda na thread da requisição, **pode** ler
  o usuário atual via `SecurityContextHolder`. Ex: auditoria.
- **`async`** — efeito de I/O externo que não deve bloquear a resposta. Padrão dos
  `*NotificationListener`: `@Async("notificationExecutor")` + `@EventListener`, delega a um service.
  Ex: e-mail (Resend), WhatsApp.

Esta skill **NÃO** cria o evento nem publica nada no service (isso é da `star-status-transition-service`),
nem cria entidade/controller/migration.

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `evento alvo` — o record em `<modulo>/domain/event/<X>StatusChangedEvent.java`, que **já deve existir**
2. `modo`: `sync` (auditoria) ou `async` (notificação)
3. `efeito desejado` — o que o listener deve fazer (ex: "registrar auditoria", "enviar e-mail + WhatsApp de status")
4. para `async`: o **método do `NotificationService`** a chamar (deve já existir) ou confirmação de que
   um método novo precisa ser criado antes (então parar e pedir)

Entradas opcionais:

5. `AuditEntityType` correspondente (para modo `sync` de auditoria), se um valor novo do enum for preciso

## Leituras obrigatórias (antes de gerar qualquer código)

1. `audit/application/listener/AuditLogListener.java` — padrão **síncrono** (auditoria), incluindo os
   helpers `getCurrentUserId()` / `getCurrentUserName()` que leem o `SecurityContextHolder`.
2. `notification/application/listener/ContractNotificationListener.java` e
   `SinistroNotificationListener.java` — padrão **assíncrono** (`@Async("notificationExecutor")`).
3. `notification/infrastructure/AsyncConfig.java` — o executor `notificationExecutor` e `@EnableAsync`.
4. O **event record** alvo — para saber quais dados já viajam no evento.
5. Para `async`: `notification/application/service/NotificationService.java` — a assinatura do método a chamar.
6. Para `sync` de auditoria: `audit/domain/enums/AuditEntityType.java` e `audit/application/service/AuditLogService.java`.
7. `references/listener-pattern.md` desta skill.

## Regra central: propagação de contexto (não errar)

- Listener **`@Async` roda em outra thread** → `SecurityContextHolder` e `TenantContextHolder`
  (ThreadLocal) **NÃO** são propagados. O listener async deve usar **somente os dados que vêm no
  evento** (por isso o evento carrega nome/e-mail/telefone do cliente, tenant/unit ids). Nunca chamar
  `SecurityContextHolder.getContext()` num listener `@Async`.
- Listener **síncrono** (`@EventListener` sem `@Async`) roda na thread da requisição → **pode** ler o
  usuário atual do `SecurityContextHolder` (é assim que a auditoria captura quem fez a ação).
- Se o efeito síncrono precisa persistir e deve participar/observar a transação, considerar
  `@TransactionalEventListener` — mas o padrão atual do projeto para auditoria é `@EventListener` simples.

## Destinos

Modo `async` (notificação) — um listener por família de evento:
- `src/main/java/.../notification/application/listener/<X>NotificationListener.java`

Modo `sync` (auditoria) — **estender** o listener existente em vez de criar outro:
- adicionar um método `on<X>StatusChanged(<X>StatusChangedEvent event)` a
  `audit/application/listener/AuditLogListener.java` (segue o padrão dos métodos já lá)

Teste:
- `src/test/java/.../<pacote-do-listener>/<Listener>Test.java`

## Estrutura obrigatória

### Async (notificação)

```java
@Slf4j
@Component
@RequiredArgsConstructor
public class <X>NotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @EventListener
    public void onStatusChanged(<X>StatusChangedEvent event) {
        log.info("<X> {} status changed: {} -> {}", event.documentNumber(), event.oldStatus(), event.newStatus());
        notificationService.notify<X>StatusChange(
                event.customerName(), event.customerEmail(), event.customerPhone(),
                event.documentNumber(), event.newStatus());
    }
}
```

### Sync (auditoria) — novo método em `AuditLogListener`

```java
@EventListener
public void on<X>StatusChanged(<X>StatusChangedEvent event) {
    auditLogService.log(
            event.tenantId(),
            AuditEntityType.<X>,
            event.entityId(),
            event.documentNumber(),        // pode ser null
            "STATUS_CHANGED",
            event.oldStatus().name(),
            event.newStatus().name(),
            getCurrentUserId(),
            getCurrentUserName());
}
```

## Regras do teste (Mockito + AssertJ)

Teste unitário puro: mockar o colaborador (`NotificationService` ou `AuditLogService`), instanciar o
listener, chamar o método diretamente (não precisa exercitar o `@Async` — testa-se a lógica, não a thread).

Cobrir no mínimo:

1. o método delega ao colaborador com os argumentos extraídos do evento (`verify(...)` + `ArgumentCaptor`)
2. para `sync`: com `SecurityContextHolder` populado (helper de teste) → `userId`/`userName` corretos;
   sem contexto → `SYSTEM`/null conforme o padrão
3. mapeamento correto de `oldStatus`/`newStatus`/tipo de entidade

Observação: a natureza `@Async` e o roteamento do evento são responsabilidade do Spring — não reteste
o framework; um teste de integração `@SpringBootTest` só se o usuário pedir verificação ponta-a-ponta.

## Workflow recomendado

1. Validar entradas; confirmar que o evento existe e, para `async`, que o método do `NotificationService` existe.
2. Ler as leituras obrigatórias.
3. Escolher o modo e o destino (novo listener async, ou estender `AuditLogListener` para sync).
4. Implementar o método, respeitando a regra de propagação de contexto.
5. Criar/atualizar o teste do listener.
6. Validar: `./gradlew compileJava` e `./gradlew test --tests "*<Listener>Test"`.

## Guardrails

- Nunca ler `SecurityContextHolder`/`TenantContextHolder` dentro de um listener `@Async` — use só os
  dados do evento.
- Não publicar eventos nem alterar o service (fora de escopo — isso é da `star-status-transition-service`).
- Não criar o event record (deve existir; parar e pedir se faltar).
- Não chamar API externa (e-mail/WhatsApp) direto no listener — delegar ao `NotificationService`.
- Async sempre com `@Async("notificationExecutor")` (o executor nomeado já existe); não criar executor novo.
- Auditoria: **estender** `AuditLogListener`, não criar um segundo listener de auditoria.
- Não engolir exceção silenciosamente de forma que esconda falha real; logar com `@Slf4j`.
- Um método de listener por tipo de evento; não multiplexar vários eventos num método.

## Saída esperada

- listener async em `notification/application/listener/<X>NotificationListener.java`, **ou** método
  novo em `AuditLogListener.java` (sync)
- teste do listener passando
- `./gradlew compileJava` verde
