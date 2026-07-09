---
name: star-status-transition-service
description: Cria ou estende um método de service de mudança de status no backend Star Next (Spring Boot 4), seguindo o padrão validateStatusTransition + publicação de ApplicationEvent. Gera a máquina de estados (switch), o método transacional que carrega a entidade escopada, valida a transição, aplica campos condicionais, publica o evento de domínio e o teste unitário com Mockito. Use quando o pedido for adicionar uma transição de status a uma entidade cujo enum de status já existe (cotação, contrato, sinistro, financeiro, etc.).
---

# Star Status Transition Service

Cria ou estende o método de service que executa uma **transição de status validada** e publica o
**evento de domínio** correspondente, seguindo exatamente o padrão de `QuotationService.updateStatus`.

Entrega:

- o método `validateStatusTransition(current, target)` (máquina de estados via `switch`)
- o método de service transacional que carrega a entidade escopada, valida a transição, aplica
  campos condicionais (ex: motivo de rejeição), captura `oldStatus`, salva e **publica o evento**
- o **event record** `<Entity>StatusChangedEvent` em `domain/event/` (se ainda não existir)
- o teste unitário do service (Mockito) cobrindo transições válidas, inválidas e publicação do evento

Esta skill **NÃO** cria controller, entidade, migration, repository nem listener. O efeito colateral
da mudança (auditoria, notificação) é responsabilidade de um **listener** — ver Guardrails.

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `nome do módulo` (ex: `contract`) — deve existir
2. `entidade` alvo (ex: `Contract`) e seu **enum de status** já existente (ex: `ContractStatus`)
3. `transições permitidas` — o mapa de estados de origem → destinos válidos
   (ex: `ACTIVE → SUSPENDED, CANCELLED`; `SUSPENDED → ACTIVE, CANCELLED`)
4. `campos condicionais por destino`, se houver (ex: exigir `cancellationReason` quando destino = `CANCELLED`)

Entradas opcionais:

5. efeito de negócio acoplado (ex: `CONVERTED` dispara `contractService.createFromQuotation`) — só se
   já for um método existente
6. campos extras do evento (número do documento, dados do cliente para notificação)

## Leituras obrigatórias (antes de gerar qualquer código)

1. `quotation/application/service/QuotationService.java` — **o padrão canônico**; ver `updateStatus`
   (linhas do `validateStatusTransition`, captura de `oldStatus`, `save`, `eventPublisher.publishEvent`).
2. `quotation/domain/event/QuotationStatusChangedEvent.java` — formato do event record.
3. O **enum de status** alvo (ex: `contract/domain/enums/ContractStatus.java`) — para conhecer os estados reais.
4. O **repository** da entidade (ex: `contract/domain/repository/ContractRepository.java`) — o finder escopado
   (`findByIdAndUnitId` / `findByIdAndTenantId`).
5. `audit/application/listener/AuditLogListener.java` — como o evento é consumido (auditoria síncrona);
   confirma que o efeito colateral vive no listener, não no service.
6. `references/status-transition-pattern.md` desta skill.

## Estrutura obrigatória do método

Seguir exatamente `QuotationService.updateStatus`:

1. `@Transactional` no método (escrita).
2. Carregar a entidade pelo finder **escopado por unidade/tenant** (`findByIdAndUnitId(...).orElseThrow(EntityNotFoundException)`).
3. Chamar `validateStatusTransition(entity.getStatus(), request.status())`.
4. Aplicar campos condicionais do destino (validando obrigatoriedade com `IllegalArgumentException`).
5. Capturar `oldStatus` **antes** de mudar.
6. `entity.setStatus(novo)` e `save`.
7. `eventPublisher.publishEvent(new <Entity>StatusChangedEvent(...))` **após** o save.
8. Disparar efeito de negócio acoplado só se for um método já existente (ex: gerar contrato).
9. Retornar o DTO de resposta (via helper `toResponse` existente).

### `validateStatusTransition`

```java
private void validateStatusTransition(<Enum> current, <Enum> target) {
    boolean valid = switch (current) {
        case ESTADO_A -> target == <Enum>.ESTADO_B || target == <Enum>.ESTADO_C;
        case ESTADO_B -> target == <Enum>.ESTADO_D;
        default -> false;
    };
    if (!valid) {
        throw new IllegalArgumentException(
                "Invalid status transition from " + current + " to " + target);
    }
}
```

`IllegalArgumentException` é o padrão do projeto para regra de negócio violada → o
`GlobalExceptionHandler` mapeia para **400**. Não invente exceção nova.

## Dependências a injetar

Adicionar ao service (via `@RequiredArgsConstructor`, campos `final`) apenas o que faltar:

- o repository da entidade
- `ApplicationEventPublisher eventPublisher`
- eventuais services de efeito acoplado, **somente se** já existirem

## Destinos

- Service: `src/main/java/.../<modulo>/application/service/<Entity>Service.java` (adicionar método;
  nunca remover/alterar métodos existentes)
- Event:   `src/main/java/.../<modulo>/domain/event/<Entity>StatusChangedEvent.java` (criar se não existir)
- Teste:   `src/test/java/.../<modulo>/application/service/<Entity>ServiceTest.java`

## Regras do teste (Mockito + AssertJ)

Teste unitário puro (sem Spring): mockar repository (`@Mock`) e `ApplicationEventPublisher` (`@Mock`),
instanciar o service com `@InjectMocks` ou construtor manual.

Cobrir no mínimo:

1. transição **válida**: entidade salva com novo status + `verify(eventPublisher).publishEvent(...)`
   com `oldStatus`/`newStatus` corretos (usar `ArgumentCaptor`)
2. transição **inválida**: `assertThatThrownBy(...).isInstanceOf(IllegalArgumentException.class)` e
   `verifyNoInteractions(eventPublisher)` / entidade **não** salva
3. campo condicional ausente (ex: motivo obrigatório) → `IllegalArgumentException`
4. entidade inexistente → `EntityNotFoundException`
5. efeito acoplado disparado apenas no destino esperado (`verify` no service mockado)

## Workflow recomendado

1. Validar entradas; confirmar que o enum de status e o finder escopado existem.
2. Ler as leituras obrigatórias.
3. Criar o event record se ainda não existir.
4. Adicionar `validateStatusTransition` + o método transacional ao service.
5. Injetar as dependências que faltarem.
6. Criar/atualizar o teste do service.
7. Validar: `./gradlew compileJava` e `./gradlew test --tests "*.<Entity>ServiceTest"`.

## Guardrails

- Não implementar auditoria/notificação **dentro** do service — publicar o evento e deixar o efeito
  colateral para um **listener** (`@EventListener` síncrono p/ auditoria; `@Async` p/ notificação).
  Para criar o listener, use a skill dedicada de listener.
- Não criar controller, entidade, migration ou repository (fora de escopo — parar e pedir se faltar).
- Publicar o evento **após** o `save`, nunca antes.
- Capturar `oldStatus` **antes** de mutar o status.
- Não usar exceção custom para transição inválida — `IllegalArgumentException` (→400).
- Sempre carregar a entidade pelo finder escopado (unit/tenant), nunca `findById` cru.
- `@Transactional` no método de escrita; cuidado com LAZY (`open-in-view=false`).
- Não remover nem reescrever métodos/transições já existentes; só adicionar.
- A máquina de estados é `switch` explícito — sem "permitir tudo" no `default` (default = inválido).

## Saída esperada

- método de transição + `validateStatusTransition` em `<Entity>Service.java`
- `<Entity>StatusChangedEvent` em `domain/event/` (se criado)
- teste do service passando com cobertura das transições válidas/inválidas e da publicação do evento
- `./gradlew compileJava` verde
