---
name: star-module-scaffold
description: Orquestra a criação de uma feature de domínio completa no backend Star Next (Spring Boot 4), do schema à API, encadeando as skills star-jpa-entity, star-status-transition-service, star-rest-controller e star-event-listener, e preenchendo as camadas intermediárias (repository JpaSpecificationExecutor com finders escopados, DTOs record, service CRUD com DataScopeSpecs). Use quando o pedido for criar um módulo/recurso novo inteiro (ex: "criar o módulo de apólices com CRUD e mudança de status") em vez de uma única camada.
---

# Star Module Scaffold

Skill **orquestradora**: cria (ou completa) uma feature de domínio inteira, na arquitetura DDD-lite
por módulo do backend, coordenando as skills granulares e preenchendo as camadas que ainda não têm
skill própria (repository, DTOs, service CRUD).

Não reimplementa o que as sub-skills fazem — **delega** a elas na ordem correta e valida cada etapa.
Se uma sub-skill obrigatória não estiver disponível no catálogo, **pare e avise** (não improvise a etapa).

## Sub-skills coordenadas (catálogo)

Antes de começar, confirmar que existem em `.claude/skills/`:

- `star-jpa-entity` — entidade + enum(s) + migration Flyway + teste
- `star-jpa-repository` — interface de repositório com finders escopados
- `star-status-transition-service` — transição validada + evento (se a feature tiver status)
- `star-rest-controller` — endpoints REST finos + teste web
- `star-event-listener` — efeito colateral do evento (auditoria/notificação) — opcional

As camadas **DTOs** e **service CRUD** ainda não têm skill dedicada; esta skill as gera inline
seguindo `references/repository-service-pattern.md` (o repositório é delegado à `star-jpa-repository`).

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `nome do módulo` (ex: `policy`) — vira o pacote `.../<modulo>/`
2. `entidade principal` (PascalCase) + `lista de atributos com tipos`
3. `tem status?` — se sim, o `enum de status` e as `transições permitidas`
4. `operações desejadas` — ex: `create`, `list`, `getById`, `updateStatus` (subconjunto do CRUD)
5. `roles` de autorização por operação
6. `escopo` do recurso — namespaced por tenant+unit? (quase sempre sim)

Entradas opcionais:

7. relacionamentos (`@ManyToOne` para `Tenant`/`Unit`/`Customer`/etc.)
8. efeito colateral na mudança de status (auditoria e/ou notificação) → aciona `star-event-listener`

## Leituras obrigatórias (antes de começar)

1. `CLAUDE.md` (raiz do backend) — a seção "Arquitetura — DDD-lite por módulo" e "Regras invioláveis".
2. Um módulo real completo como referência de layout: `quotation/` (api, application/{service,dto},
   domain/{entity,enums,event,repository}).
3. `quotation/domain/repository/QuotationRepository.java` e `shared/security/DataScopeSpecs.java`
   — padrão de repository + query escopada.
4. `references/repository-service-pattern.md` desta skill.
5. As `SKILL.md` das sub-skills que serão acionadas (para respeitar as entradas obrigatórias de cada uma).

## Estrutura de pacotes a criar

```
<modulo>/
├── api/                         <Entity>Controller.java              (via star-rest-controller)
├── application/
│   ├── service/                 <Entity>Service.java                 (CRUD inline + star-status-transition-service)
│   └── dto/                     Create<Entity>Request, Update<Entity>StatusRequest, <Entity>Response
├── domain/
│   ├── entity/                  <Entity>.java                        (via star-jpa-entity)
│   ├── enums/                   <Entity>Status.java                  (via star-jpa-entity)
│   ├── event/                   <Entity>StatusChangedEvent.java      (via star-status-transition-service)
│   └── repository/              <Entity>Repository.java              (inline)
└── infrastructure/              (só se houver client/adapter externo)
```

## Ordem de orquestração (determinística)

1. **Validar** entradas e disponibilidade das sub-skills no catálogo.
2. **Entidade + schema** → acionar `star-jpa-entity` (entidade, enums, migration Flyway, teste da entidade).
3. **Repository** → acionar `star-jpa-repository` (`interface <Entity>Repository extends
   JpaRepository<<Entity>, UUID>` + `JpaSpecificationExecutor` quando o service usa specs, finders
   escopados `findByIdAndUnitId`/`findAllByUnitId...`).
4. **DTOs** (inline) → records de request (`@Valid` + Bean Validation, reusando `@CPF/@Placa/...`) e response.
5. **Service** (inline) → `create`/`list`/`getById` usando `DataScopeSpecs` e finders escopados,
   com `toResponse` helper. Escopo `SELLER` restringe por `ownedBySeller` quando aplicável.
6. **Transição de status** → se a feature tem status, acionar `star-status-transition-service`
   (adiciona `validateStatusTransition` + `updateStatus` + publica `<Entity>StatusChangedEvent`).
7. **Controller** → acionar `star-rest-controller` para cada operação (rota namespaced, `validateAccess`,
   `@PreAuthorize`, teste `@WebMvcTest`).
8. **Efeito colateral** → se pedido, acionar `star-event-listener` (auditoria sync e/ou notificação async).
9. **Validação final** → `./gradlew compileJava` e `./gradlew test` (ao menos os testes das novas classes).

Entre cada etapa, **confirmar que a etapa anterior compila** antes de prosseguir. Se uma sub-skill
parar por entrada faltando, repassar a pergunta ao usuário e retomar.

## Regras invioláveis herdadas (do CLAUDE.md)

Estas valem para tudo que a orquestração gerar — as sub-skills já as aplicam, mas confirme:

- Isolamento multi-tenant: rota `/api/v1/tenants/{tenantId}/units/{unitId}/...`; `validateAccess(tenantId)`
  na 1ª linha de todo handler; queries escopadas por unidade via `DataScopeSpecs`; `SELLER` restrito
  aos próprios registros.
- `@PreAuthorize` em todo endpoint; DTOs validados; erros via `GlobalExceptionHandler`.
- `ddl-auto=validate` → toda mudança de schema é migration Flyway nova (`V{N}`, N lido do diretório).
- Efeito colateral de status via **listener**, não no service.

## Guardrails

- Não improvisar uma etapa cuja sub-skill esteja ausente — parar e avisar qual falta.
- Não pular a validação de compilação entre etapas (evita cascata de erros).
- Não recriar um módulo/entidade já existente; nesse caso, tratar como **completar** (adicionar só o que falta).
- Não inventar operações, campos ou relacionamentos não pedidos.
- Preservar tudo que já existe no módulo; a orquestração é aditiva.
- Manter os nomes/ordem de artefatos consistentes com o layout de `quotation/`.
- Não misturar responsabilidades: cada camada no seu pacote; controller fino; regra no service;
  efeito colateral no listener.

## Saída esperada

- pacote `<modulo>/` completo nas camadas pedidas, compilando
- migration `V{N}` alinhada com a entidade
- endpoints REST namespaced e autorizados
- transição de status + evento (se aplicável) e listener (se pedido)
- testes das novas classes passando; `./gradlew compileJava` verde
- um resumo do que cada sub-skill gerou e o que ficou de fora do escopo
