# Notification v2 — Plano de execução

> **Branch:** `feat/notification-modulo-v2` (criada de `main` em `312dce0`, 2026-08-28)
> **Supera:** `docs/plans/2026-03-01-notification-module.md` e `-design.md` (históricos — descrevem
> `JavaMailSender` e um enum `NotificationChannel` que foram deliberadamente removidos)
> **Estado:** ✅ **executado** — as 10 fases estão implementadas na branch, com a suíte verde.
> As fases 2–4 entraram num commit só (a assinatura do `EmailService` e o canal WhatsApp são um
> movimento só: separá-las deixaria um commit intermediário quebrado ou marcando `ENVIADO` para
> algo que nunca saiu). Falta o **teste manual** da seção "Verificação end-to-end".

---

## Context

O módulo `notification` foi implementado em 2026-03-01 e **as 10 tasks daquele plano foram
integralmente executadas** (`e496fd2` → `19349ba`). O código depois evoluiu além do doc:
JavaMailSender→Resend (`89d8329`), `@EventListener`→`@TransactionalEventListener(AFTER_COMMIT)`
(`f0d6290`), enum `NotificationChannel` removido como código morto (`1766363`), isolamento de
canais + remetente white-label por tenant (`6867930`), aviso ao vendedor (`ebf76a0`).

**O doc é que está desatualizado; o módulo não está inacabado em relação a ele.** O que está
incompleto é o módulo **como produto**:

1. **WhatsApp nunca enviou nada.** `app.whatsapp.api-url` está vazio em dev, prod e test → todo
   envio cai em `log.warn("WhatsApp API URL not configured")`. E `notification/infrastructure/
   WhatsAppClient` aponta para um intermediário estilo Evolution API com credencial **global**,
   enquanto `whatsapp/infrastructure/WhatsAppCloudApiClient` (oficial, credencial por tenant/unit)
   já roda em produção no funil Flows. Dois caminhos; o morto fura o isolamento multi-tenant.
2. **4 gatilhos para 9 eventos de domínio.** O associado não é avisado quando a cotação é
   aprovada, quando o contrato nasce, nem quando a mensalidade vence. `LeadStatusChangedEvent`
   é publicado e ninguém consome — nem a auditoria.
3. **Zero rastro.** Sem tabela, retry ou idempotência. Falha da Resend = `log.error` e a
   notificação some. Não há como responder "o associado foi avisado?".
4. **White-label pela metade.** O remetente é por tenant, mas os 3 templates são fixos
   ("Star Next", `#1a237e`) mesmo com `Tenant.logoUrl`/`primaryColor` disponíveis.
5. **Resíduos** da migração SMTP→Resend em `.env.example`, `application-test.properties`, README.

**Decisões do usuário (2026-08-27), já travadas:** unificar WhatsApp no Cloud API por tenant;
tabela + retry + histórico; os 4 gatilhos novos; branding por tenant nos templates.

---

## Skills a usar em cada fase

O padrão da casa é gerar código pelas skills do projeto, não do zero. Mapa por fase:

| Fase | Skill | Por quê |
|---|---|---|
| 1 — entidade + migration | **`star-jpa-entity`** | gera entidade estendendo `BaseEntity`, enums, migration com detecção do próximo `V{N}` e teste unitário |
| 1 — repositório | **`star-jpa-repository`** | finders escopados por unidade, `JpaSpecificationExecutor`, `@Query` JPQL/nativa |
| 2, 3, 4 — services/infra | **`skill-eng-star:star-backend-modulo`** | camadas `application/`+`infrastructure/` fora dos moldes das skills de camada única |
| 5 — endpoint REST | **`star-rest-controller`** | namespacing `/tenants/{tenantId}/units/{unitId}/...`, `TenantAccessValidator`, `@PreAuthorize`, Swagger, teste `@WebMvcTest` |
| 6, 7, 8 — listeners | **`star-event-listener`** (modo assíncrono) | `@Async("notificationExecutor")` + `@TransactionalEventListener(AFTER_COMMIT)` no molde exato dos existentes |
| todas — antes de cada PR | **`star-multitenant-review`** | conhece os símbolos reais: `validateUnitAccess`, `DataScopeSpecs`, migration faltando, status HTTP |

`star-module-scaffold` **não** se aplica: não é módulo novo, é evolução de um existente.
`star-status-transition-service` **não** se aplica: `Notification` não tem transição de status
disparada por usuário (o `NotificationOutbox` é quem muda o estado, mecanicamente).

---

## Descobertas que condicionam o desenho (leia antes de codar)

1. **`fly.toml:42` → `min_machines_running = 2`** e não há ShedLock no `build.gradle.kts`. Todo
   `@Scheduled` roda nas **duas** máquinas. `FinancialOverdueJob` escapa porque faz UPDATE em lote
   idempotente; retry/cobrança **não** são. → `claim_token` + `FOR UPDATE SKIP LOCKED` (Fase 3).
   **Não existe nenhum `@Lock`/`SKIP LOCKED`/`FOR UPDATE` no projeto hoje — este é o primeiro.**
2. **`FinancialOverdueJob.markOverdue()` faz bulk `@Modifying` JPQL e não publica evento nenhum.**
   O javadoc diz que é escolha deliberada ("estado mecânico derivado da data"). Logo, notificar
   vencimento **não pode** sair de `FinancialEntryStatusChangedEvent`. → job próprio (Fase 9).
3. **`UnitRepository.findActiveByIdAndActiveTenant` e `findByWhatsappPhoneNumberIdWithTenant` já
   existem com `JOIN FETCH u.tenant`** — o padrão de resolver Unit+Tenant fora de transação já
   está estabelecido (webhook do WhatsApp). O resolver da Fase 2 é o mesmo padrão.
4. **`customers.email` é `NOT NULL`** (`V12`). E-mail para associado nunca falta por falta de dado.
   Já `leads.customer_email` é nulável — a Fase 8 precisa de guarda.
5. **`PhoneValidator` aceita 10–11 dígitos, sem DDI**; `WhatsAppCloudApiClient` exige E.164.
   `Sanitizer` só tem `digitsOnly`. Sem um `PhoneNumbers.toE164Br`, **todo** envio pelo Cloud API
   falha. (Fase 4)
6. **`app.whatsapp.flows.*` (`WhatsAppFlowsConfig`) é prefixo filho de `app.whatsapp`
   (`WhatsAppConfig`).** Deletar `WhatsAppConfig` é seguro, mas **apague a classe antes de remover
   as properties**, nunca o contrário.
7. **`financial_entries.contract_id` é NULÁVEL** (`V37:5`) — lançamento avulso. As queries da
   Fase 9 precisam de `fe.contract is not null`, senão NPE.
8. **`TenantAccessValidator` tem `validateAccess`, `validateUnitAccess` e
   `validateTenantWideAccess`.** Rota namespaced por unidade usa **`validateUnitAccess`**.
9. **`thymeleaf-layout-dialect` NÃO está no `build.gradle.kts`** — o layout da Fase 2 usa inclusão
   nativa (`th:fragment` + `th:replace`), não `layout:decorate`.
10. **Os records `ContractCreatedEvent`, `LeadStatusChangedEvent` e `QuotationStatusChangedEvent`
    são construídos em testes** (`ContractFinancialListenerTest`, `LeadServiceTest`). Enriquecê-los
    quebra a compilação desses testes — só o construtor, não a lógica. Rode
    `./gradlew compileTestJava` a cada fase.
11. **Não existe uma única coluna `jsonb` no schema.** O `payload` vai como `TEXT` com JSON
    serializado por Jackson — não vale introduzir o mapeamento por isto.
12. **`DataScopeSpecs` já tem `inUnit`, `withStatus`, `withType`, `hasId`, `withContractId`.**

---

## Fase 1 — Fundação de persistência (entidade + V53 + outbox)

**Skill:** `star-jpa-entity` (entidade+enums+migration+teste), depois `star-jpa-repository`.
**Objetivo:** dar à notificação uma linha no banco, sem ainda mudar o comportamento de envio.

### `V53__create_notifications.sql`

⚠️ **Confirme o próximo `V{N}` lendo o diretório** — V1..V52 eram contíguas em 2026-08-28.
Siga o estilo de `V48__create_leads.sql`: comentário explicando o *porquê* de cada decisão.

```sql
-- Notificação como registro de primeira classe. Até aqui o módulo era fire-and-forget: `log.error`
-- e reza. Sem linha no banco não há histórico para o suporte responder "o aviso saiu?", não há
-- retry para falha transitória da Resend/Meta, e nada distingue "não enviamos" de "enviamos e o
-- provedor recusou".
CREATE TABLE notifications (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id   UUID NOT NULL REFERENCES units(id)   ON DELETE CASCADE,

    channel VARCHAR(20) NOT NULL,
    type    VARCHAR(40) NOT NULL,
    status  VARCHAR(20) NOT NULL DEFAULT 'PENDENTE',

    -- Destinatário DESNORMALIZADO de propósito: é o endereço/telefone efetivamente usado no envio.
    -- Se o cadastro do associado mudar depois, o histórico precisa continuar dizendo para onde foi.
    recipient      VARCHAR(255) NOT NULL,
    recipient_name VARCHAR(255),

    subject VARCHAR(255),      -- NULL em WHATSAPP
    body    TEXT NOT NULL,     -- texto do WhatsApp / resumo legível do e-mail (é o que o histórico mostra)
    -- Variáveis do template Thymeleaf, serializadas. O HTML NÃO é persistido: re-renderizar no
    -- retry é barato e faz a tentativa seguinte já pegar o branding corrigido do tenant.
    -- TEXT, não JSONB — não há nenhum JSONB no schema hoje.
    payload TEXT,

    source_type VARCHAR(30) NOT NULL,
    source_id   UUID NOT NULL,

    attempts        INT NOT NULL DEFAULT 0,
    last_attempt_at TIMESTAMPTZ,
    -- NULL = terminal, não reagendar. Elegibilidade: status='PENDENTE' AND next_attempt_at <= now().
    next_attempt_at TIMESTAMPTZ,
    sent_at         TIMESTAMPTZ,
    error_message   TEXT,
    -- id devolvido pelo provedor (Resend / Meta): chave para o suporte cruzar com o painel deles.
    provider_message_id VARCHAR(255),

    -- Reivindicação do lote pelo job de retry. fly.toml fixa min_machines_running = 2 e não há
    -- ShedLock: as duas máquinas rodam o mesmo @Scheduled. Token + FOR UPDATE SKIP LOCKED evita
    -- entrega dobrada sem trazer dependência nova.
    claim_token UUID,

    -- Idempotência dos gatilhos disparados por JOB (lembrete/vencimento), que releem o mesmo
    -- conjunto todo dia. NULL nos gatilhos por evento, que já são únicos por transição.
    dedupe_key VARCHAR(120),

    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    -- @Version de BaseEntity. Sem ela ddl-auto=validate derruba o boot.
    version BIGINT NOT NULL DEFAULT 0,

    CONSTRAINT chk_notification_channel CHECK (channel IN ('EMAIL','WHATSAPP')),
    CONSTRAINT chk_notification_status  CHECK (status  IN ('PENDENTE','ENVIADO','FALHOU')),
    CONSTRAINT chk_notification_type CHECK (type IN (
        'SINISTRO_STATUS','CONTRACT_STATUS','CONTRACT_WELCOME','QUOTATION_DECISION',
        'SELLER_OPPORTUNITY','LEAD_STATUS_SELLER','PAYMENT_DUE_SOON','PAYMENT_OVERDUE')),
    CONSTRAINT chk_notification_source_type CHECK (source_type IN (
        'QUOTATION','LEAD','CONTRACT','SINISTRO','FINANCIAL_ENTRY'))
);

-- Listagem do painel é sempre escopada por unidade (DataScopeSpecs.inUnit), ordenada por createdAt DESC.
CREATE INDEX idx_notifications_unit_created ON notifications(unit_id, created_at DESC);
CREATE INDEX idx_notifications_unit_status  ON notifications(unit_id, status);
-- Histórico de UM contrato/sinistro/lançamento (aba "notificações" da entidade de origem).
CREATE INDEX idx_notifications_source ON notifications(source_type, source_id);
-- Índice do job de retry. PARCIAL: só as linhas elegíveis entram, mantendo a varredura barata
-- mesmo quando a tabela ficar dominada por ENVIADO.
CREATE INDEX idx_notifications_retry ON notifications(next_attempt_at) WHERE status = 'PENDENTE';
CREATE INDEX idx_notifications_claim ON notifications(claim_token) WHERE claim_token IS NOT NULL;
-- Idempotência dos jobs. Parcial porque a maioria das linhas tem dedupe_key NULL.
CREATE UNIQUE INDEX uq_notifications_dedupe_key ON notifications(dedupe_key) WHERE dedupe_key IS NOT NULL;
```

### Criar

- **`notification/domain/entity/Notification.java`** — estende `BaseEntity`.
  `@ManyToOne(fetch = LAZY)` para `Tenant` e `Unit` (**não** UUID solto como `AuditLog`): é o que
  faz `DataScopeSpecs.inUnit(unitId)` funcionar verbatim na Fase 5. `payload`/`body` com
  `columnDefinition = "TEXT"` (padrão de `FinancialEntry.description`).
- **`notification/domain/enums/`** — 4 enums:
  - `NotificationChannel { EMAIL, WHATSAPP }` *(volta com razão de ser: agora é coluna persistida —
    foi deletado em `1766363` por ninguém consultar)*
  - `NotificationStatus { PENDENTE, ENVIADO, FALHOU }`
  - `NotificationType` — 8 valores, cada um carregando `emailTemplate()` e `audience()`
    (`CUSTOMER`/`SELLER`). Colapsar "evento de negócio" e "template" num enum só evita dois campos
    que precisam concordar.
  - `NotificationSourceType { QUOTATION, LEAD, CONTRACT, SINISTRO, FINANCIAL_ENTRY }`
- **`notification/domain/repository/NotificationRepository.java`** — `JpaRepository` +
  `JpaSpecificationExecutor` (obrigatório p/ Fase 5) + `existsByDedupeKey` + claim (Fase 3).
- **`notification/application/service/NotificationOutbox.java`** — **única** classe que escreve na
  tabela:
  - `Optional<UUID> enqueue(NotificationRequest)` — `@Transactional`. `dedupeKey` já existente →
    `Optional.empty()`; captura `DataIntegrityViolationException` do índice único como no-op (a
    checagem prévia é otimização, o índice é a garantia — duas máquinas checam simultaneamente).
  - `markSent(id, providerMessageId)` / `markRetry(id, error)` / `markPermanentFailure(id, error)`
    — `@Transactional(propagation = REQUIRES_NEW)`, p/ a marcação sobreviver a outra transação.
  - Backoff **aqui**, não no job: `nextAttemptAt = now + base * 3^(attempts-1)` com jitter ±20%;
    `attempts >= maxAttempts` → `markPermanentFailure`.
- **`notification/application/dto/NotificationRequest.java`** — record `(tenantId, unitId, channel,
  type, sourceType, sourceId, recipient, recipientName, subject, body, Map<String,Object> vars,
  dedupeKey)`.

**Invariante de estado — documentar no javadoc do enum:**

| status | significado | retentável? |
|---|---|---|
| `PENDENTE` + `next_attempt_at <= now()` | na fila | sim, pelo job |
| `PENDENTE` + `next_attempt_at` futuro | em backoff ou sob lease de outra máquina | não agora |
| `ENVIADO` | provedor aceitou (`provider_message_id` preenchido) | terminal |
| `FALHOU` | esgotou tentativas **ou** erro não-retentável | terminal, `next_attempt_at = NULL` |

### Modificar

- **`notification/infrastructure/NotificationConfig.java`** — blocos aninhados
  `Retry { maxAttempts=4; baseBackoff=PT5M; batchSize=50; leaseDuration=PT10M; }` e
  `DueReminder { daysBefore=3; }`.
- **`application-{dev,prod}.properties` + `src/test/resources/application-test.properties`** —
  `app.notification.retry.*`, `app.notification.due-reminder.days-before`.

### Verificar
- `./gradlew test` — o boot com Testcontainers roda Flyway + `ddl-auto=validate`; divergência entre
  `Notification.java` e a V53 derruba **todos** os testes de contexto. Esse é o teste da migration.
- `NotificationOutboxTest` (Mockito): dedupe duplicado → `Optional.empty()`; backoff 5/15/45 min;
  4ª tentativa → `FALHOU` com `nextAttemptAt` nulo.

---

## Fase 2 — Contexto por tenant, branding e e-mail que reporta falha

**Skill:** `skill-eng-star:star-backend-modulo`.
**Objetivo:** resolver Unit+Tenant uma vez por notificação e fazer o `EmailService` parar de engolir
o erro (o outbox precisa saber).

### Modificar

**`account/domain/repository/UnitRepository.java`** — novo finder no padrão de
`findByWhatsappPhoneNumberIdWithTenant`:
```java
@Query("SELECT u FROM Unit u JOIN FETCH u.tenant WHERE u.id = :unitId")
Optional<Unit> findByIdWithTenant(@Param("unitId") UUID unitId);
```
Deliberadamente **sem** filtrar `active`: contrato de unidade desativada ainda precisa avisar o
associado do cancelamento (ver risco R4).

**`notification/application/service/EmailService.java`** — três mudanças:
1. `send(...)` retorna `response.getId()` e **propaga** exceção. O `try/catch` sobe para o
   `NotificationDispatcher`, que é quem sabe registrar a falha. **Reescrever o javadoc atual**
   ("captura ampla... não pode abortar o método assíncrono") — a razão dele desaparece quando
   existe uma linha `FALHOU`.
2. `resolveFrom` vira função pura `resolveFrom(String tenantEmailFromAddress, String
   tenantEmailFromName)`; some a dependência `TenantRepository` (hoje há um `findById` redundante
   por e-mail enviado). **`stripHeaderUnsafe` fica como está** — defesa em profundidade legítima
   e testada.
3. Nova assinatura recebe `Map<String,Object> vars` já enriquecido com branding.

### Criar

- **`notification/application/service/NotificationContextResolver.java`** —
  `@Transactional(readOnly = true) Optional<NotificationContext> resolve(UUID unitId)`. Transação
  curta, `findByIdWithTenant`, devolve **record totalmente materializado**: o chamador (`@Async`,
  fora de transação) nunca toca proxy LAZY.

  > **Onde mora o lookup sem violar "listener só usa dados do evento":** ele **não** vai para o
  > listener. O listener continua repassando só `event.tenantId()`/`event.unitId()`. É o
  > `NotificationDispatcher` — um `@Service`, que legitimamente abre transações — que chama o
  > resolver. A regra do listener permanece literalmente verdadeira. É a mesma solução que
  > `WhatsAppWebhookService` já usa fora de request com `open-in-view=false`.

- **`notification/infrastructure/NotificationContext.java`** (record): `tenantId, tenantName,
  logoUrl, primaryColor, emailFromAddress, emailFromName, unitId, unitName, unitPhone, unitEmail,
  whatsappPhoneNumberId, whatsappAccessToken, whatsappEnabled`.

- **`notification/infrastructure/NotificationBranding.java`** — converte o contexto nas variáveis
  do layout, **com sanitização**:
  - `brandPrimaryColor`: só `^#[0-9A-Fa-f]{6}$`; senão default `#1a237e`.
    ⚠️ **Correção de segurança, não estética:** `Tenant.primaryColor` vem do banco e é concatenado
    num atributo `style` do e-mail — sem validação é CSS injection no HTML enviado a terceiros.
    Mesmo espírito do `stripHeaderUnsafe` que já existe ali ao lado.
  - `brandLogoUrl`: só `https://`; senão `null` e o template renderiza o nome em texto.
  - `brandName` = `Tenant.name`; `unitPhone`/`unitEmail` = `Unit.phone`/`Unit.email` (V51), com
    fallback para `Tenant.phone`/`Tenant.email`.

### Templates

**Criar `src/main/resources/templates/email/layout.html`.**
⚠️ **Não usar `thymeleaf-layout-dialect` — não está no `build.gradle.kts`.** Inclusão nativa:
```html
<html th:fragment="base(content)" xmlns:th="http://www.thymeleaf.org">
  <!-- cabeçalho: th:style="'background-color:' + ${brandPrimaryColor}",
       th:if/th:src="${brandLogoUrl}", fallback th:text="${brandName}" -->
  <div th:replace="${content}"></div>
  <!-- rodapé: ${unitName}, ${unitPhone}, ${unitEmail} -->
</html>
```
**Modificar `sinistro-status.html`, `contract-status.html`, `seller-opportunity.html`:**
```html
<html th:replace="~{email/layout :: base(~{::main})}"><body><main> ...miolo... </main></body></html>
```
Some o `<h1>Star Next</h1>` hardcoded e o `#1a237e` fixo de cada arquivo.

### Verificar
- `EmailServiceTest` — renomear `sendSwallowsTemplateErrors` → `sendPropagatesTemplateErrors`
  (`assertThatThrownBy`). Os 3 testes de `resolveFrom` passam a chamar a função pura, sem mockar
  `TenantRepository` — ficam mais simples.
- Novo `NotificationBrandingTest`: `primaryColor = "red; background:url(x)"` → default;
  `logoUrl = "javascript:..."` → descartado.
- Novo `EmailTemplateRenderTest` — `TemplateEngine` standalone, renderiza os 3 templates e assere
  que o HTML contém o nome do tenant e o telefone da unidade (prova o layout).

---

## Fase 3 — Dispatcher, retry job e a quebra do god-service

**Skill:** `skill-eng-star:star-backend-modulo`.
**Objetivo:** persistir + despachar + retentar, com uma responsabilidade por classe.

### Como o `NotificationService` deixa de ser god-service

| Classe | Responsabilidade única | Conhece |
|---|---|---|
| `NotificationService` | **intenção de negócio**: traduz um fato de domínio em 1..2 `NotificationRequest` | composers + outbox |
| `notification/application/message/*Messages` | **redação**: assunto + texto + vars por gatilho | só enums de domínio |
| `NotificationOutbox` | **estado**: insere, marca, calcula backoff | só o repositório |
| `NotificationDispatcher` | **roteamento e I/O**: resolve contexto, escolhe canal, traduz sucesso/erro em transição | `EmailService`, `TenantWhatsAppSender`, resolver, outbox |
| `NotificationRetryJob` | **agendamento**: reivindica lote e chama o dispatcher | repositório + dispatcher |

Os switches de `sinistroEmailSubject`, `sinistroStatusMessage`, `contractEmailSubject`,
`contractStatusMessage` migram para `SinistroMessages`/`ContractMessages`. O retry **não** entra no
`NotificationService` — entra no par `RetryJob → Dispatcher → Outbox`, que ele nem importa.

### Criar

- **`notification/application/message/NotificationContent.java`** — record `(subject, body, vars)`.
- **`notification/application/message/{Sinistro,Contract,Quotation,Financial,Seller}Messages.java`**
  — classes finais utilitárias (padrão `DataScopeSpecs`/`Sanitizer`: construtor privado, estáticos).
- **`notification/application/service/NotificationDispatcher.java`**
  ```java
  @Async("notificationExecutor") public void dispatchAsync(UUID notificationId); // job de retry
  public void dispatch(UUID notificationId);                                     // thread async do listener
  ```
  Fluxo: carrega `Notification` → `contextResolver.resolve(unitId)` (ausente →
  `markPermanentFailure`) → vars = payload + branding → roteia por `channel` → sucesso:
  `markSent(id, providerId)`; exceção: **classifica**.

  **Classificação de erro** (evita retry inútil):
  - *Retentável* (`markRetry`): timeout, `IOException`, HTTP 5xx, HTTP 429.
  - *Permanente* (`markPermanentFailure`): HTTP 4xx exceto 429, destinatário inválido, tenant sem
    template HSM, unidade sem `whatsappPhoneNumberId`.

- **`notification/application/service/NotificationRetryJob.java`**
  ```java
  @Scheduled(cron = "${app.notification.retry.cron:0 */5 * * * *}")
  public void retryPending() {
      UUID claim = UUID.randomUUID();
      int claimed = repo.claimBatch(claim, now, lease, batchSize);  // tx própria, curta
      if (claimed == 0) return;
      repo.findByClaimToken(claim).forEach(dispatcher::dispatch);   // I/O FORA da tx
  }
  ```

- **Claim atômico no `NotificationRepository`** — a peça que faz isso funcionar com 2 máquinas:
  ```java
  @Modifying(clearAutomatically = true)
  @Query(nativeQuery = true, value = """
      UPDATE notifications
         SET claim_token = :claim, attempts = attempts + 1, last_attempt_at = :now,
             next_attempt_at = :lease, updated_at = :now, version = version + 1
       WHERE id IN (SELECT id FROM notifications
                     WHERE status = 'PENDENTE' AND next_attempt_at <= :now
                     ORDER BY next_attempt_at
                     LIMIT :batchSize
                     FOR UPDATE SKIP LOCKED)
      """)
  int claimBatch(...);
  ```
  Três decisões embutidas, cada uma resolvendo um modo de falha real:
  - `FOR UPDATE SKIP LOCKED` → a segunda máquina pula as travadas em vez de bloquear.
  - `next_attempt_at = :lease` (now + 10 min) **no próprio claim** → se a máquina morrer num deploy
    da Fly, a linha volta a ser elegível sozinha em 10 min. Sem isso, um kill deixa notificação
    presa em `PENDENTE` para sempre.
  - `attempts + 1` **no claim, não no resultado** → task que morre repetidamente consome tentativas
    e termina em `FALHOU`, em vez de loop infinito.
  - `UPDATE ... RETURNING` foi descartado: `@Modifying` não devolve linhas de forma portátil. Duas
    queries com `claim_token` são mais chatas e infinitamente mais previsíveis.

### Modificar

- **`NotificationService`** — vira fachada:
  ```java
  public void notifySinistroStatusChange(UUID tenantId, UUID unitId, UUID sinistroId, ...) {
      var content = SinistroMessages.statusChange(customerName, claimNumber, newStatus);
      enqueueBoth(tenantId, unitId, NotificationType.SINISTRO_STATUS,
                  NotificationSourceType.SINISTRO, sinistroId,
                  customerName, customerEmail, customerPhone, content, null);
  }
  ```
  ⚠️ **Todos os métodos ganham `unitId` + id da entidade de origem.** Os eventos já carregam ambos.
  `enqueueBoth` isola cada canal num try/catch (mantendo o invariante testado por
  `NotificationServiceTest.emailFailureDoesNotSuppressWhatsApp`) e chama `dispatcher.dispatch(id)`
  para cada linha criada.
- **Os 3 listeners existentes** — passam `event.unitId()` e o id da entidade. Sem outra mudança.
- **`AsyncConfig`** — `queueCapacity` 100→500, `maxPoolSize` 5→8. Cada task agora faz 1 SELECT +
  1..2 INSERT + I/O externo, contra só I/O antes. O `RejectedExecutionHandler` que descarta
  **permanece** — ver risco R1.

### Verificar
- `NotificationDispatcherTest`: sucesso → `markSent` com id do provedor; 503 → `markRetry`;
  400 → `markPermanentFailure`; contexto ausente → `markPermanentFailure`.
- `NotificationRetryJobTest`: `claimBatch` = 0 → dispatcher nunca chamado; = 3 → 3 dispatches.
- `NotificationClaimIntegrationTest` (`@DataJpaTest` + Testcontainers,
  `@Transactional(propagation = NOT_SUPPORTED)`): dois `claimBatch` consecutivos com tokens
  distintos — o segundo devolve 0. Prova o lease.
- `NotificationServiceTest` — não mocka mais `WhatsAppService`; verifica que falha ao enfileirar
  EMAIL não impede o enfileiramento de WHATSAPP.

---

## Fase 4 — WhatsApp Cloud API por tenant + a verdade sobre HSM

**Skill:** `skill-eng-star:star-backend-modulo` + `star-jpa-entity` (para a V54).
**Objetivo:** aposentar o intermediário Evolution e enviar pela API oficial, credencial por tenant.

### A resposta honesta sobre a janela de 24h

Os fatos, sem maquiagem:

1. A Meta só aceita `type: "text"` para número que **enviou mensagem ao negócio nas últimas 24h**.
   Fora dela responde **erro 131047** — a chamada é **rejeitada**, não entregue em silêncio.
2. Portanto: **trocar `WhatsAppClient` por `WhatsAppCloudApiClient` não faz as notificações de
   status funcionarem por WhatsApp.** Hoje nada é enviado; depois desta fase, para associado que
   não iniciou conversa, a Meta **recusa** com erro explícito. O ganho real é **observabilidade**
   (`FALHOU` + `error_message` no histórico), não entrega.
3. A única forma suportada de iniciar conversa é **template HSM aprovado** (`type: "template"`).
   Exige, **por tenant** (cada WABA tem os seus): criar no Business Manager, submeter à aprovação
   (horas a dias), escolher categoria (**UTILITY** para status/cobrança; **MARKETING** sujeita a
   opt-out) e ter opt-in do associado.
4. Consequência: **texto livre nunca é tentado fora de conversa comprovadamente aberta.** Tentar
   seria queimar reputação do número por nada.

### `V54__create_tenant_whatsapp_templates.sql`

Mapa por tenant `NotificationType → template HSM aprovado`. Tabela, não JSONB em `tenants`: a Meta
obriga template por WABA, o mapeamento é consultado por chave, e a `UNIQUE` impede conflito.
```sql
CREATE TABLE tenant_whatsapp_templates (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    notification_type VARCHAR(40) NOT NULL,
    template_name VARCHAR(120) NOT NULL,   -- nome aprovado na WABA DO TENANT
    language_code VARCHAR(10) NOT NULL DEFAULT 'pt_BR',
    active BOOLEAN NOT NULL DEFAULT true,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    version BIGINT NOT NULL DEFAULT 0,
    CONSTRAINT uq_tenant_whatsapp_template UNIQUE (tenant_id, notification_type)
);
```

### Criar

- **`notification/infrastructure/TenantWhatsAppSender.java`** — decide nesta ordem:
  1. `!whatsappEnabled` ou credencial nula → **a `Notification` WHATSAPP nem é criada** (decisão no
     `NotificationService`, não aqui). Unidade sem WhatsApp geraria uma linha `FALHOU` para *toda*
     mudança de status, inundando o histórico. É canal desligado, não falha — mesmo tratamento que
     `Seller.notifyWhatsapp = false` já recebe.
  2. Telefone não normalizável para E.164 → `markPermanentFailure`.
  3. Existe `TenantWhatsAppTemplate` ativo para o tipo → **`sendTemplateMessage`** (HSM). É o
     caminho que efetivamente entrega.
  4. Não existe → **`markPermanentFailure`** com mensagem explícita: *"Tenant sem template HSM
     aprovado para SINISTRO_STATUS; fora da janela de 24h a Meta rejeita texto livre (erro
     131047)."* Retry não ajuda — `next_attempt_at = NULL`.
- **`notification/infrastructure/PhoneNumbers.java`** — `Optional<String> toE164Br(String raw)`:
  `Sanitizer.digitsOnly` → 10/11 dígitos ⇒ prefixa `55`; 12/13 começando com `55` ⇒ usa como está;
  qualquer outra coisa ⇒ `Optional.empty()`.

### Modificar

- **`whatsapp/infrastructure/WhatsAppCloudApiClient.java`** — novo
  `String sendTemplateMessage(phoneNumberId, accessToken, toPhone, templateName, languageCode,
  List<String> bodyParams)` + records de payload.
  ⚠️ Diferente dos métodos existentes, este **propaga** a exceção (os atuais engolem e retornam
  `null`) — o dispatcher precisa do erro para classificar. **Método novo**, não alterar
  `sendTextMessage`/`sendFlowMessage`, que têm 3 consumidores contando com o comportamento atual.

**Sobre o "fallback":** o e-mail **não é fallback** do WhatsApp — os dois canais já são enfileirados
como linhas independentes, e sempre foram. O que muda é a honestidade do registro: o histórico
mostra `EMAIL/ENVIADO` + `WHATSAPP/FALHOU (sem template HSM)`, e o operador sabe o que fazer.
**E-mail é o canal garantido; WhatsApp é condicionado a configuração do tenant.** Levar isso para a
documentação de onboarding.

### Deletar
`notification/infrastructure/WhatsAppClient.java`, `notification/infrastructure/WhatsAppConfig.java`,
`notification/application/service/WhatsAppService.java`.

### Modificar (⚠️ nesta ordem — descoberta 6)
**Primeiro** apagar as classes; **depois** remover `app.whatsapp.api-url` / `api-token` de
`application-dev.properties:42-43`, `application-prod.properties:42-43`,
`application-test.properties:26-27`. As chaves `app.whatsapp.flows.*` **ficam**.

### Verificar
- `TenantWhatsAppSenderTest`: com template → `sendTemplateMessage`; sem → `markPermanentFailure`
  com a mensagem sobre HSM; `whatsappEnabled = false` → nenhuma chamada.
- `PhoneNumbersTest`: `"(11) 98888-7777"` → `"5511988887777"`; `"5511988887777"` → inalterado;
  `"123"` → vazio.
- `grep -rn "WhatsAppClient\|app.whatsapp.api-" src/` deve voltar vazio.

---

## Fase 5 — Endpoint REST de histórico

**Skill:** `star-rest-controller`.

**`notification/api/NotificationController.java`** —
`@RequestMapping("/api/v1/tenants/{tenantId}/units/{unitId}/notifications")`, `@Tag`.

| Método | Rota | `@PreAuthorize` |
|---|---|---|
| GET | `/` | `hasAnyRole('OWNER','ADMIN','MANAGER')` |
| GET | `/{notificationId}` | idem |
| POST | `/{notificationId}/retry` | `hasAnyRole('OWNER','ADMIN')` |

Todos chamam **`tenantAccessValidator.validateUnitAccess(tenantId, unitId)`** — não
`validateAccess`, porque a rota é namespaced por unidade (mesmo padrão do
`FinancialEntryController`).

⚠️ **SELLER fica de fora, deliberadamente.** `Notification` não tem `seller_id`, então
`DataScopeSpecs.ownedBySeller` não a alcança, e a tabela contém e-mail/telefone de associados de
**toda** a unidade. Dar `SELLER` sem restrição seria vazamento cross-seller; adicionar `seller_id`
só para isso poluiria a entidade com um campo que 6 dos 8 gatilhos não têm. **Decisão registrada,
não esquecimento — a `star-multitenant-review` vai olhar exatamente isto.**

**Filtros:** `status`, `channel`, `type`, `sourceId`, `startDate`, `endDate`;
`@PageableDefault(sort = "createdAt", direction = DESC)`.

**`notification/application/service/NotificationQueryService.java`** — `Specification` =
`DataScopeSpecs.inUnit(unitId)` + `withStatus` + `withType` (**já existem**) + predicados locais
para `channel` e janela de datas, no molde de `AuditLogService.buildSpecification`.
`retry(unitId, id)` valida status `FALHOU` (senão `IllegalArgumentException` → 400 pelo
`GlobalExceptionHandler`), zera `attempts`, `nextAttemptAt = now`, `status = PENDENTE`, chama
`dispatchAsync`.

**`NotificationResponse`** (record) — **não expõe `payload`** (dados que não precisam sair da API)
nem `claimToken`/`dedupeKey` (mecânica interna).

### Verificar
`NotificationControllerTest` (`@WebMvcTest`): SELLER → 403; `tenantId` divergente do JWT → 403;
ADMIN → 200 ordenado por `createdAt` DESC; `retry` sobre `ENVIADO` → 400.

---

## Fase 6 — Gatilho (a): cotação APPROVED/REJECTED → associado

**Skill:** `star-event-listener` (modo assíncrono).

**Nenhuma mudança em `QuotationStatusChangedEvent`** — já carrega `customerName/Email/Phone`,
`vehiclePlate`, `tenantId`, `unitId`.

**Criar `notification/application/listener/QuotationNotificationListener.java`** — `@Async` +
`AFTER_COMMIT`, com guarda `if (newStatus != APPROVED && newStatus != REJECTED) return;`.
`CONVERTED` é coberto pelas boas-vindas do contrato (Fase 7); dois e-mails na mesma transição é
ruído. **Criar `templates/email/quotation-decision.html`** + `QuotationMessages.decision(...)`.

⚠️ **O `rejectionReason` não vai para o associado.** Existe no `Quotation` mas não no evento, e é
texto interno do vendedor ("cliente sumiu", "placa suspeita"). Mensagem genérica + convite a falar
com a unidade (cujo telefone o rodapé branded da Fase 2 já traz). Se um dia quiserem o motivo,
enriquece-se o evento com um campo **separado**, voltado ao associado.

**Atualizar `NotificationListenerWiringTest`** — caso `quotationNotification_firesAsyncAfterCommit`.

---

## Fase 7 — Gatilho (c): contrato criado → boas-vindas

**Skill:** `star-event-listener`.

### Estratégia de enriquecimento — por que enriquecer o record, e não criar um segundo evento
- É o padrão do repo (`QuotationCreatedEvent`, `LeadCapturedEvent`, todos os `*StatusChangedEvent`).
- **`ContractFinancialListener` não muda nem uma linha**: usa só `event.contractId()` e
  `event.unitId()`, que continuam com o mesmo nome. Adicionar componentes a um record é aditivo
  para os leitores.
- Só existe **um** publicador (`ContractService.createFromQuotation:62`), e lá `saved.getCustomer()`,
  `saved.getQuotation()` e `getContractNumber()` estão carregados — zero risco de LAZY.

**Modificar `contract/domain/event/ContractCreatedEvent.java`** — acrescentar `contractNumber,
customerId, customerName, customerEmail, customerPhone, vehiclePlate, monthlyFee, startedAt`.
Atualizar o javadoc, que hoje diz "Carrega apenas os IDs; o consumidor carrega o contrato" → passa a
"carrega os IDs **para o consumidor síncrono** e os dados materializados **para o assíncrono**".

**Modificar `ContractService.java:62`** — preencher a partir de `saved` e `quotation`.
**Criar `ContractWelcomeNotificationListener`** (`@Async` + `AFTER_COMMIT`),
`templates/email/contract-welcome.html`, `ContractMessages.welcome(...)`.

*Por que existe:* o contrato **nasce ACTIVE sem passar por `updateStatus`**, então
`ContractStatusChangedEvent` nunca dispara na criação — hoje ninguém avisa o associado de que ele
está protegido.

⚠️ **Quebra de compilação:** `ContractFinancialListenerTest` constrói
`new ContractCreatedEvent(id, tenantId, unitId)` — adicionar os argumentos.

**Atualizar `NotificationListenerWiringTest`** — `contractWelcome_firesAsyncAfterCommit`. É o teste
mais valioso do arquivo depois desta fase: prova que **dois consumidores do mesmo
`ContractCreatedEvent` têm fases diferentes** — financeiro síncrono na transação, notificação
assíncrona depois do commit — que é o erro fácil de cometer aqui.

---

## Fase 8 — Gatilho (d): `LeadStatusChangedEvent` → vendedor

**Skill:** `star-event-listener`.

**Modificar `quotation/domain/event/LeadStatusChangedEvent.java`** — acrescentar `sellerId`
(nulável), `sellerName, sellerEmail, sellerPhone, sellerNotifyEmail, sellerNotifyWhatsapp` (mesmo
shape de `LeadCapturedEvent`) **e `actorUserId`**. Enriquecer é gratuito: **o evento não tem nenhum
consumidor hoje**.

**Modificar `LeadService.updateStatus` (~183)** — preencher de `lead.getSeller()` (nulável) e
`userDetails`, dentro da transação. Atualizar o javadoc do evento, que hoje diz "Nenhum listener
consome este evento ainda... notificação ao vendedor entra por listener" — é exatamente esta fase.

**Criar `LeadStatusNotificationListener`** com **duas** guardas:
1. `sellerId == null` → nada a notificar (mesma lógica de `onLeadCaptured`).
2. **`actorUserId` == o próprio vendedor → não notifica.** Em 90% dos casos é o próprio vendedor
   mudando o status do próprio lead; e-mail para quem acabou de clicar é ruído que treina o usuário
   a ignorar notificações. O valor real é quando um MANAGER mexe no lead de alguém. Se preferirem
   notificar sempre, basta remover a guarda — mas ela é o default.

Guarda extra: **`leads.customer_email` é nulável** (ao contrário de `customers.email`).

**Criar `templates/email/lead-status-seller.html`** + `SellerMessages.leadStatusChange(...)`
(`NotificationType.LEAD_STATUS_SELLER`, `sourceType = LEAD`).

⚠️ **Quebra de compilação:** `LeadServiceTest` verifica o evento publicado — ajustar asserções.
**Atualizar `NotificationListenerWiringTest`.**

**Fechar também a lacuna de auditoria** (o buraco real deste evento): adicionar `LEAD` a
`audit/domain/enums/AuditEntityType.java` + `onLeadStatusChanged` no `AuditLogListener` (síncrono,
`@EventListener`, como os outros cinco). **Sem migration** — `V28:4` grava `entity_type` como
`VARCHAR(50)` sem CHECK constraint.

---

## Fase 9 — Gatilho (b): cobrança financeira (a vencer + vencida)

**Skill:** `skill-eng-star:star-backend-modulo` + `star-jpa-repository` (projeções).

### Por que job, e não evento

`FinancialEntryStatusChangedEvent` **não é enriquecido**. Três razões:
1. **Ele não dispara no caso que importa.** `FinancialOverdueJob` marca `VENCIDO` por bulk UPDATE e
   não publica nada. Enriquecer notificaria só as mudanças manuais no painel.
2. **"Mensalidade a vencer" não é mudança de status.** O lançamento continua `PENDENTE`. É consulta
   por data — e consulta por data é job.
3. Mexer no `markOverdue` para publicar evento por linha desfaz uma decisão documentada do módulo
   `financial` e troca 1 UPDATE por N SELECTs + N UPDATEs + N eventos, sem ganho.

O contato do associado, que o evento não tem, vem de **projeção JPQL** — nem N+1, nem LAZY.

### Criar `notification/application/service/FinancialNotificationJob.java`
```java
@Scheduled(cron = "${app.notification.financial.cron:0 0 4 * * *}")  // 04:00, DEPOIS do overdue (03:30)
@Transactional(readOnly = true)
public void run() { notifyDueSoon(); notifyOverdue(); }
```
- **A vencer:** `PENDENTE`, `MENSALIDADE`, `RECEITA`, `due_date` em `[hoje+N, hoje+N+1)`
  (N = `app.notification.due-reminder.days-before`, default 3). `dedupeKey = "FIN_DUE_SOON:"+entryId`.
- **Vencida:** `VENCIDO`, mesmos filtros, `due_date` em `[ontem, hoje)` — só o dia seguinte ao
  vencimento, **não** o backlog. ⚠️ Sem essa janela, a primeira execução em produção dispara uma
  notificação para **cada** mensalidade vencida desde sempre. `dedupeKey = "FIN_OVERDUE:"+entryId`.
- **A `dedupeKey` substitui o ShedLock aqui:** as duas máquinas rodam às 04:00, montam os mesmos
  `dedupeKey`, e `uq_notifications_dedupe_key` deixa passar exatamente uma linha. Também torna o job
  seguro para reexecução manual.

### Modificar `financial/domain/repository/FinancialEntryRepository.java`
Projeção no estilo das agregações já existentes:
```java
@Query("""
    select new br.com...notification.application.dto.BillingNotificationTarget(
        fe.id, fe.tenant.id, fe.unit.id, fe.contract.contractNumber,
        fe.contract.customer.name, fe.contract.customer.email, fe.contract.customer.phone,
        fe.amount, fe.dueDate)
    from FinancialEntry fe
    where fe.status = :status and fe.type = MENSALIDADE and fe.direction = RECEITA
      and fe.contract is not null
      and fe.dueDate >= :start and fe.dueDate < :end
    """)
List<BillingNotificationTarget> findBillingTargets(...);
```
⚠️ **`fe.contract` é nulável** (`V37:5` — lançamentos avulsos do `FinancialEntryController`). O
`is not null` é obrigatório, senão NPE.

**Criar `templates/email/payment-reminder.html`** — um template para os dois casos, com variável
`tone` (`due_soon`/`overdue`). Dois `NotificationType` porque o filtro do histórico precisa
distingui-los; um template porque o layout é idêntico. + `FinancialMessages.dueSoon/.overdue`.

### Verificar
- `FinancialNotificationJobTest` (Mockito): 2 alvos → 2 `enqueue`; segunda execução com
  `existsByDedupeKey = true` → 0 `enqueue`.
- Integração (`@SpringBootTest` + Testcontainers): 1 entry vencida ontem + 1 vencida há 90 dias →
  só a de ontem notifica.

---

## Fase 10 — Higiene de configuração e documentação

| Arquivo | Mudança |
|---|---|
| `.env.example:45-49` | **remover** bloco `SMTP_*` — não há `spring-boot-starter-mail` no classpath desde a migração para Resend |
| `.env.example` (bloco WhatsApp) | **remover** `WHATSAPP_API_URL`/`WHATSAPP_API_TOKEN`; **adicionar** `WHATSAPP_FLOWS_RSA_PRIVATE_KEY` e `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` (lidos em `application-{dev,prod}.properties:46-47` e não documentados) |
| `.env.example:57` | `NOTIFICATION_FROM_NAME=Star Protecao` → `Star Next` (nome antigo de simulação, proibido pelo CLAUDE.md do diretório-pai) |
| `.env.example` | **adicionar** as novas `app.notification.retry.*`. ⚠️ **`RESEND_API_KEY` já está lá (linha 21) — não "adicionar".** ⚠️ **`RESEND_FROM`/`RESEND_TO` NÃO são código morto: `e2e/05-upload-dashboard-email.spec.ts` os usa no teste opcional de envio real. Manter.** |
| `src/test/resources/application-test.properties:22-23` | **remover** `spring.mail.host/port` (morto) |
| `src/test/resources/application-test.properties:26-27` | **remover** `app.whatsapp.api-url/api-token` (feito na Fase 4) |
| `README.md:157` | linha "E-mail": `SMTP_*` → `RESEND_API_KEY`; linha "WhatsApp": `WHATSAPP_API_URL/TOKEN` → `WHATSAPP_FLOWS_*` + nota de que as credenciais de envio são **por tenant, no banco** |
| `docs/plans/2026-03-01-notification-module{,-design}.md` | banner no topo: **históricos**, apontando para este doc. Não reescrever — registram um desenho abandonado de propósito |
| `CLAUDE.md` (seção "Fluxos que valem conhecer") | acrescentar o fluxo de notificação persistida + a regra dos 24h da Meta |

---

## Riscos e trade-offs

**R1 — Saturação do executor ainda perde notificação (o furo que a persistência *não* fecha).**
O `RejectedExecutionHandler` do `AsyncConfig` descarta a task sob saturação. Como o `enqueue`
acontece **dentro** da task assíncrona, uma task rejeitada morre antes de existir linha no banco — e
o retry job não tem o que retentar. A persistência protege contra falha de **provedor**, não contra
saturação do **pool**.
*Mitigação nesta entrega:* fila 100→500, pool 5→8, `log.error` no handler.
*Correção real (opcional, Fase 11):* tornar o listener `AFTER_COMMIT` **síncrono** — ele só faz o
INSERT (~1ms, sem I/O) — e mover o `@Async` para `dispatchAsync`. Aí a rejeição do dispatch é
inofensiva: a linha está `PENDENTE` e o job pega em ≤5 min. Custo: (i) o
`NotificationListenerWiringTest` muda de invariante ("listener é AFTER_COMMIT; o *dispatch* é
@Async"); (ii) ⚠️ **exceção lançada num `afterCommit` propaga para fora de `commit()`** no
`AbstractPlatformTransactionManager` — viraria 500 numa request já commitada, exigindo `try/catch`
obrigatório em cada listener. **Não fazer agora**; revisitar se a fila de fato saturar.

**R2 — WhatsApp continuará não entregando enquanto não houver template HSM aprovado por tenant.**
Depois do deploy da Fase 4, o painel mostra `WHATSAPP/FALHOU` para toda mudança de status até cada
tenant aprovar seus templates. Pode parecer "regressão" para quem não leu — **comunicar antes de
subir**, e considerar não enfileirar o canal WHATSAPP para tenants sem template mapeado.

**R3 — Crescimento da tabela `notifications`.** Sem expurgo, cresce monotonicamente. Não incluído
(volume atual baixo; apagar histórico é decisão de negócio/compliance). Dívida registrada:
`NotificationRetentionJob` apagando `ENVIADO` com `created_at < now() - N meses`.

**R4 — Notificação de unidade/tenant inativos.** `findByIdWithTenant` **não** filtra `active`.
Escolha deliberada (cancelar contrato de unidade desativada ainda precisa avisar), mas significa que
suspender um tenant inadimplente não silencia os e-mails com a marca dele. Se incomodar, o filtro
entra no resolver numa linha.

**R5 — Fases 6–9 fazem 3 enriquecimentos de record em sequência.** Cada um quebra 1–2 testes. Rodar
`./gradlew compileTestJava` a cada fase, não só no fim.

**R6 — `EmailService` deixa de engolir exceção.** Se outra classe passar a chamá-lo direto sem o
dispatcher, uma falha da Resend propaga. Hoje só o `NotificationService` o usa — garantir que
continue assim.

**R7 — Dois jobs novos + `FinancialOverdueJob` disputam a madrugada.** Cronograma: 03:30 overdue
(existente) → 04:00 notificação financeira → retry a cada 5 min o dia todo. `batchSize = 50` limita
o estrago por ciclo.

---

## Fora de escopo, e por quê

1. **Rastrear a janela de 24h do WhatsApp** (persistir `last_inbound_at` por telefone). Exige
   interceptar todo webhook inbound + tabela nova; o lugar natural é o módulo `whatsapp`, ao lado de
   `WhatsAppFlowSession`. Ganho marginal enquanto quase nenhum associado inicia conversa.
2. ~~**UI/CRUD dos templates HSM por tenant.**~~ ✅ **A API foi FEITA (2026-08-29)**, na branch
   `feat/cadastro-templates-hsm`; plano e registro em `2026-08-29-templates-hsm-plano-execucao.md`.
   A condição escrita aqui ("endpoint só faz sentido depois do primeiro tenant com templates
   aprovados") se cumpriu com o deploy da v2 entrando na fila. O que mudou em relação ao previsto:
   não é um CRUD por `id`, é um **upsert por `NotificationType`** — a UNIQUE `(tenant_id,
   notification_type)` não filtra por `active`, então desativar não libera o slot e um `POST` daria
   409 permanente a quem trocasse um template reprovado. E o cadastro **valida o nome na WABA antes
   de gravar** (existe no idioma, está `APPROVED`, corpo com exatamente `{{1}}` e `{{2}}`): sem isso,
   nome errado só apareceria no primeiro envio real. **A tela** continua fora — é o repositório do
   front.
3. **Webhooks de status de entrega** (Resend `email.delivered/bounced`, Meta `statuses`). `ENVIADO`
   significa "provedor aceitou", não "chegou". Exige endpoints públicos com validação de assinatura
   — feature própria, do tamanho desta.
4. **Enriquecer `FinancialEntryStatusChangedEvent`** — faria sentido para "pagamento confirmado"
   (`PAGO`), fora dos 4 gatilhos pedidos.
5. ~~**Preferências/opt-out do associado**~~ — ✅ **FEITO (V55, 2026-08-29)**, na branch
   `feat/notification-optout-associado`. Era o bloqueador do WhatsApp para associado, como previsto
   aqui. O que entrou: `Customer.notifyEmail` (default `true`, opt-out) e `notifyWhatsapp` (default
   `false`, opt-in, com `whatsappOptInAt`/`whatsappOptInSource` como prova exigida pela Meta e pela
   LGPD); `NotificationService.enqueueBoth` consulta as preferências antes de enfileirar e **canal
   desligado não gera linha**; link "Descadastrar" no rodapé + header `List-Unsubscribe`, servido por
   `GET/POST /api/v1/public/notificacoes/descadastrar/{token}` em dois passos; opt-in capturado no
   funil público e editável pelo painel. **A tela** continua fora — é o repositório do front.
6. ~~**Timeout nos clientes HTTP**~~ — ✅ **FEITO (2026-08-29)**, na branch
   `feat/timeouts-clientes-http`. Plano e registro de execução em
   `2026-08-29-timeouts-clientes-http-plano-execucao.md`. Descoberta que muda o que está escrito
   aqui: o SDK da Resend **tinha** os 10s do default do OkHttp; quem estava de fato sem teto era o
   `WhatsAppCloudApiClient` — e, junto com ele, `PowerCrmClient` e `WdApiFipeClient`, no funil
   público. O e-mail saiu do SDK para `RestClient`, o que também **apagou o regex de status** do
   `NotificationDispatcher` (`resendStatus`): o status agora vem do protocolo. `batch-size` caiu de
   50 para 25 porque, com teto por chamada, o pior caso do lote passou a ter que caber no lease —
   senão a outra máquina reivindicaria as mesmas linhas e reenviaria.
7. **`SELLER` no endpoint de histórico** — ver Fase 5.
8. **Retenção/expurgo** — R3.
9. **Cache do `NotificationContext`** — o saldo já é neutro: a Fase 2 remove o
   `tenantRepository.findById` que o `EmailService` fazia por e-mail. Otimizar antes de medir seria
   prematuro.
10. **UI no `star-protecao-admin`** — hoje o front só toca notificação em
   `src/routes/unit/configuracoes/round-robin.page.tsx`. O endpoint da Fase 5 é o pré-requisito.

---

## Ordem de execução

`1 → 2 → 3 → 4 → 5 → {6, 7, 8} → 9 → 10`

Fases 1–3 são fundação e não mudam comportamento observável (e-mail continua saindo, agora com
histórico). A **Fase 4 é a única com impacto visível imediato** (WhatsApp passa a falhar de forma
explícita) — subir com comunicação prévia. Fases 6–8 são independentes entre si. A 9 é a maior e
depende de tudo.

Merge em **PRs separadas** por fase (ou por bloco 1–3 / 4–5 / 6–9 / 10). Fases 1–3 já entregam valor
sozinhas.

---

## Verificação end-to-end

```bash
docker-compose up -d                          # Postgres local :5433
./gradlew build                               # Testcontainers valida V53/V54 + ddl-auto=validate
./gradlew test --tests "*notification*"
./gradlew compileTestJava                     # a cada fase que enriquece um record
```

Manual, com `RESEND_API_KEY` no `.env`:
1. `./gradlew bootRun`; criar cotação → aprovar → conferir o e-mail **e** a linha `ENVIADO` em
   `notifications`.
2. Converter a cotação → conferir o e-mail de boas-vindas do contrato **e** os 2 lançamentos
   financeiros (prova que síncrono e assíncrono coexistem no mesmo evento).
3. Trocar `RESEND_API_KEY` por valor inválido, disparar de novo → conferir `FALHOU`, `attempts=1`,
   `next_attempt_at` preenchido; restaurar a chave e conferir o reenvio pelo job.
4. `GET /api/v1/tenants/{t}/units/{u}/notifications` como MANAGER (200) e como SELLER (403).

```bash
API_URL=http://localhost:8080 npx playwright test e2e/03-quotation-flow.spec.ts
```

**Antes de cada PR:** rodar a skill `star-multitenant-review` sobre o diff — o endpoint da Fase 5 e
as queries de escopo do dispatcher são exatamente o que ela cobre.
