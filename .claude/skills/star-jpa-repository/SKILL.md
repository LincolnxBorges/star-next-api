---
name: star-jpa-repository
description: Cria a interface de repositório Spring Data JPA de uma entidade de domínio no backend Star Next (Spring Boot 4), com finders escopados por unidade/tenant (findByIdAndUnitId, findAllByUnitId...), paginação, counts para dashboard, JpaSpecificationExecutor quando o service usa DataScopeSpecs, e @Query JPQL para buscas/agregações. Use quando o pedido for adicionar o repositório de uma entidade existente, ou completar finders num repositório já existente.
---

# Star JPA Repository

Cria (ou completa) a **interface de repositório** de uma entidade de domínio, seguindo o padrão
Spring Data do projeto. O Spring Data **auto-implementa** a interface — esta skill **não** cria classe
de implementação.

É a peça entre a entidade (`star-jpa-entity`) e o service. A `star-module-scaffold` gera isto inline;
use esta skill quando quiser criar/estender só o repositório, com controle fino dos finders.

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `nome do módulo` e `entidade` alvo (ex: `financial` / `FinancialEntry`) — a entidade **já deve existir**
2. `finders desejados` — quais buscas o service precisa (ex: buscar por id escopado, listar por unidade,
   contar por status). Se o usuário não souber, derivar do service que vai consumir (leia-o).

Entradas opcionais:

3. `usa DataScopeSpecs?` — se o service lista com `Specification` (quase sempre sim p/ listagem) →
   estender `JpaSpecificationExecutor`
4. `campos de filtro/busca` — para derived queries ou `@Query` de busca textual
5. `agregações` — counts/sequências (ex: próximo número de contrato/sinistro)

## Leituras obrigatórias (antes de gerar qualquer código)

1. A **entidade alvo** e seus relacionamentos (para saber os caminhos de escopo: `unit.id`, `tenant.id`,
   `contract.id`, `customer.id`).
2. Repositórios de referência conforme o caso:
   - padrão completo com specs + counts: `quotation/domain/repository/QuotationRepository.java`
   - `@Query` JPQL (busca textual, sequência): `customer/.../CustomerRepository.java` e
     `contract/.../ContractRepository.java`
   - mínimo enxuto: `financial/domain/repository/FinancialEntryRepository.java`
3. `shared/security/DataScopeSpecs.java` — se o service usa specs, o repositório precisa de
   `JpaSpecificationExecutor` para habilitá-las (`findAll(spec, pageable)`, `findOne(spec)`).
4. O **service consumidor** (se já existe) — para gerar exatamente os finders que ele chama, nada a mais.
5. `references/repository-pattern.md` desta skill.

## Estrutura obrigatória

```java
public interface <Entity>Repository
        extends JpaRepository<<Entity>, UUID>, JpaSpecificationExecutor<<Entity>> {
    // ...
}
```

- Sempre `JpaRepository<<Entity>, UUID>` (id é UUID em `BaseEntity`).
- `JpaSpecificationExecutor<<Entity>>` **apenas se** o service usa `DataScopeSpecs`/`Specification`.
  Se o repositório só faz derived queries + `@Query` (como `CustomerRepository`), pode omitir.
- Sem classe de implementação — Spring Data gera em runtime.

## Regras dos finders

- **Escopo multi-tenant é obrigatório**: nunca exponha `findById` cru para recurso escopado. O finder
  de item único é `findByIdAndUnitId(UUID id, UUID unitId)` (retorna `Optional`).
- Listagens: `Page<<Entity>> findAllByUnitId(UUID unitId, Pageable pageable)` e variações
  `...AndStatus`, `...AndCustomerId`, `...AndSellerId` conforme o filtro.
- Counts p/ dashboard: `long countByUnitIdAndStatus(...)`, `long countByTenantIdAndStatus(...)`, etc.
- Existência: `boolean existsBy<Campo>(...)`.
- Preferir **derived queries** (nome do método) quando a consulta é simples e escopada.
- Usar **`@Query` (JPQL)** quando: busca textual multi-campo (`LIKE lower(concat('%', :s, '%'))`),
  comparação case-insensitive (`lower(c.email) = lower(:email)`), agregação/sequência
  (`SELECT COALESCE(MAX(CAST(SUBSTRING(...))), 0) ...`). Anotar parâmetros com `@Param` quando o nome importar.
- Nomes derivados devem casar com os caminhos reais da entidade (`unit.id` → `...ByUnitId`).

## Destinos

- Repositório: `src/main/java/.../<modulo>/domain/repository/<Entity>Repository.java`
  (criar; se já existir, **adicionar** finders sem remover os existentes)

## Sobre testes

Repositório derivado do Spring Data normalmente **não** ganha teste unitário próprio (é o framework que
implementa). Só criar teste quando houver **`@Query` com lógica não trivial** (busca textual, sequência,
agregação) — nesse caso, um teste de fatia `@DataJpaTest` com Testcontainers (o projeto já usa
Testcontainers/Postgres), inserindo dados e verificando o resultado da query. Para derived queries
simples, não testar o framework.

## Workflow recomendado

1. Validar entradas; confirmar que a entidade existe; ler o service consumidor se houver.
2. Ler as leituras obrigatórias (entidade + repositório de referência + `DataScopeSpecs` se aplicável).
3. Decidir se estende `JpaSpecificationExecutor` (service usa specs?).
4. Criar/estender a interface com os finders exatos que o consumidor precisa.
5. Para consultas complexas, escrever `@Query` JPQL com `@Param`.
6. Validar: `./gradlew compileJava`. Se criou `@Query` não trivial, opcionalmente um `@DataJpaTest`.

## Guardrails

- Não criar classe de implementação — Spring Data auto-implementa a interface.
- Nunca expor `findById` cru para recurso multi-tenant; usar finder escopado por unidade/tenant.
- Não estender `JpaSpecificationExecutor` "por precaução" — só quando o service usa specs.
- Não inventar finders que ninguém consome; gerar o que o service precisa (ou o usuário pediu).
- Derived query só quando o nome fica legível; consulta complexa → `@Query` JPQL (não SQL nativo, salvo necessidade real).
- Não remover/renomear finders existentes; a operação é aditiva.
- Não testar o framework; teste só `@Query` com lógica própria (via `@DataJpaTest` + Testcontainers).
- Manter o repositório no pacote `domain/repository/` do módulo.

## Saída esperada

- interface `<Entity>Repository` em `<modulo>/domain/repository/`, compilando
- finders escopados cobrindo o que o service consome
- `@Query` JPQL para buscas/agregações não triviais, com `@Param`
- `./gradlew compileJava` verde
