---
name: star-jpa-entity
description: Cria uma entidade JPA padronizada em um módulo do backend Star Next (Spring Boot 4 / Java 25), estendendo BaseEntity, junto com os enums necessários, a migration Flyway correspondente (com detecção do próximo V{N}) e o teste unitário da entidade. Use quando o pedido for adicionar ou completar uma entidade de domínio dentro de um módulo existente em `src/main/java/.../<modulo>/domain/`.
---

# Star JPA Entity

Cria ou completa uma **entidade de domínio JPA** dentro de um módulo existente do backend, junto com:

- enums de domínio que ela use (`domain/enums/`)
- a **migration Flyway** que cria/altera a tabela (`db/migration/V{N}__*.sql`)
- o **teste unitário** da entidade (construção, getters, defaults, invariantes simples)

Esta skill **NÃO** cria controller, DTO, repository, service nem listener. O foco é só a camada
de domínio persistente + schema + teste da entidade.

## Entradas obrigatórias (trava)

Se qualquer item faltar, **pare e peça** — não infira.

1. `nome do módulo` (ex: `financial`, `quotation`) — deve existir em `src/main/java/.../<modulo>/`
2. `nome da entidade` (PascalCase, ex: `FinancialEntry`)
3. `lista de atributos com tipos` (ex: `amount: BigDecimal`, `dueDate: OffsetDateTime`, `type: FinancialEntryType`)
4. para cada campo: se é **obrigatório** (`nullable = false`) e, para strings/decimais, `length`/`precision,scale` quando relevante

Entradas opcionais:

5. `nome da tabela` (default: `snake_case` plural do nome da entidade)
6. relacionamentos (`@ManyToOne` para `Tenant`/`Unit`/`Customer`/etc.)
7. valores de enum, se um enum novo precisar ser criado

## Leituras obrigatórias (antes de gerar qualquer código)

1. `shared/domain/BaseEntity.java` — classe base (id UUID, createdAt, updatedAt). **Toda entidade a estende.**
2. Uma entidade real do mesmo estilo: `quotation/domain/entity/Quotation.java`
3. Um enum real: `quotation/domain/enums/QuotationStatus.java`
4. A **última migration** em `src/main/resources/db/migration/` para descobrir o próximo `V{N}`
   (ordene por versão: `ls src/main/resources/db/migration | sort -V | tail -1`).
5. Uma migration real de tabela (ex: a última) para reproduzir o estilo SQL (checks, índices, FKs).
6. `references/entity-pattern.md` e `references/migration-pattern.md` desta skill.

## Validações iniciais

1. Confirmar que `src/main/java/.../<modulo>/domain/` existe.
2. Confirmar o próximo número de migration lendo o diretório (não confie no CLAUDE.md — ele pode
   estar desatualizado; a verdade é o diretório `db/migration/`).
3. Se a entidade já existir, tratar como **completar/alterar**, não recriar — e qualquer mudança de
   schema vira **nova** migration (nunca editar migration já aplicada).

## Destinos obrigatórios

- Entidade: `src/main/java/.../<modulo>/domain/entity/<Entity>.java`
- Enum(s):  `src/main/java/.../<modulo>/domain/enums/<Enum>.java` (apenas os que a entidade usa)
- Migration: `src/main/resources/db/migration/V{N}__<descricao_snake_case>.sql`
- Teste:    `src/test/java/.../<modulo>/domain/entity/<Entity>Test.java`

## Estrutura obrigatória da entidade

Seguir exatamente o padrão de `Quotation.java`:

- `@Entity` + `@Table(name = "<tabela>")`
- Lombok: `@Getter @Setter @NoArgsConstructor @AllArgsConstructor @Builder`
- `extends BaseEntity` (nunca redeclarar `id`, `createdAt`, `updatedAt`)
- Relacionamentos com `@ManyToOne(fetch = FetchType.LAZY)` + `@JoinColumn(name = "<fk>_id", nullable = ...)`
- Enums persistidos com `@Enumerated(EnumType.STRING)` + `@Column(length = N)`
- Defaults com `@Builder.Default` quando houver valor inicial (ex: status inicial)
- Decimais monetários: `@Column(precision = 10..12, scale = 2)`
- Colunas com nome diferente do campo: `@Column(name = "snake_case")`

Ver o esqueleto completo em `references/entity-pattern.md`.

## Regras da migration Flyway

- **`ddl-auto=validate`**: o schema NÃO é gerado pelo Hibernate. Toda entidade nova ou campo novo
  **exige** migration Flyway, senão o boot falha na validação.
- Nome: `V{N}__<descricao>.sql`, `N` sequencial = (última versão do diretório) + 1.
- Reproduza o estilo do projeto (ver `references/migration-pattern.md`):
  - `id UUID PRIMARY KEY DEFAULT gen_random_uuid()`
  - FKs multi-tenant: `tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE` e
    `unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE` quando o recurso for escopado.
  - `created_at`/`updated_at`: `TIMESTAMPTZ NOT NULL DEFAULT now()`
  - Enums viram `VARCHAR(N)` + `CONSTRAINT chk_<tabela>_<campo> CHECK (<campo> IN (...))`
  - Índices por unidade para colunas de filtro: `CREATE INDEX idx_<tabela>_<campo> ON <tabela>(unit_id, <campo>)`
- Colunas em `snake_case`; tabela em `snake_case` plural.
- Para alteração de coluna existente (rename/drop/tipo/nulabilidade): revise o SQL com cuidado — é
  **destrutivo**; confirme com o usuário antes de gerar.

## Regras do teste unitário

Objetivo: cobrir a superfície observável da entidade (não precisa de contexto Spring — é POJO).

Cobrir no mínimo:

1. construção via `@Builder` com todos os campos
2. leitura correta de todos os getters
3. default de status/flags via `@Builder.Default` (ex: status inicial = `PENDING`)
4. `equals`/`hashCode` só se forem sobrescritos (não são, por padrão — não teste o gerado por Lombok à toa)

Estilo:

- JUnit 5 + AssertJ (`assertThat(...)`), já disponíveis no classpath de teste.
- Sem Testcontainers nem `@SpringBootTest` — teste puro de POJO.

## Workflow recomendado

1. Validar entradas obrigatórias; se faltar, parar e pedir.
2. Ler as leituras obrigatórias (BaseEntity, entidade e enum de referência, última migration).
3. Descobrir o próximo `V{N}` a partir do diretório de migrations.
4. Criar/atualizar enum(s) em `domain/enums/`.
5. Criar/atualizar a entidade em `domain/entity/`.
6. Criar a migration `V{N}__...sql`.
7. Criar/atualizar o teste da entidade.
8. Validar: `./gradlew compileJava` e `./gradlew test --tests "*.<Entity>Test"`.
9. Opcional: `./gradlew flywayValidate` / subir o app local para conferir que a migration bate com a entidade.

## Guardrails

- Não gerar controller, DTO, repository, service ou listener (fora de escopo).
- Não redeclarar `id`/`createdAt`/`updatedAt` — vêm de `BaseEntity`.
- Nunca editar uma migration já existente; toda mudança de schema = migration nova.
- Não confiar no número de migration citado em documentação; ler o diretório.
- Não usar `EnumType.ORDINAL` — sempre `STRING`.
- Não inventar relacionamentos que o usuário não pediu.
- Confirmar antes de gerar SQL destrutivo (drop/rename/alter de coluna existente).

## Saída esperada

- entidade em `<modulo>/domain/entity/<Entity>.java`
- enum(s) necessários em `<modulo>/domain/enums/`
- migration `V{N}__<descricao>.sql` alinhada campo-a-campo com a entidade
- teste em `src/test/.../<modulo>/domain/entity/<Entity>Test.java`
- `./gradlew compileJava` e o teste da entidade passando
