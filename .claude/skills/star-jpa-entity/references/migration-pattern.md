# Migration Pattern (Flyway — Star Next backend)

`ddl-auto=validate`: o Hibernate **não** cria tabelas. Toda entidade/campo novo exige migration,
ou o boot falha na validação de schema.

## Descobrir o próximo número

```bash
ls src/main/resources/db/migration | sort -V | tail -1
```

`N = ` (versão da última) `+ 1`. **Não** confie em números citados em documentação (podem estar
defasados); a verdade é o diretório. Arquivo: `V{N}__<descricao_snake_case>.sql`.

## Estilo real (extraído de `V37__create_financial_entries_table.sql`)

```sql
CREATE TABLE <tabela_snake_plural> (
    id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
    tenant_id UUID NOT NULL REFERENCES tenants(id) ON DELETE CASCADE,
    unit_id UUID NOT NULL REFERENCES units(id) ON DELETE CASCADE,
    <fk>_id UUID REFERENCES <outra_tabela>(id),
    status VARCHAR(20) NOT NULL DEFAULT 'PENDING',
    amount DECIMAL(12,2) NOT NULL,
    due_date TIMESTAMPTZ NOT NULL,
    description TEXT,
    created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
    CONSTRAINT chk_<tabela>_status CHECK (status IN ('PENDING', 'APPROVED', 'REJECTED'))
);

CREATE INDEX idx_<tabela>_unit ON <tabela>(unit_id);
CREATE INDEX idx_<tabela>_status ON <tabela>(unit_id, status);
```

## Regras de tradução entidade → SQL

| Na entidade | Na migration |
|---|---|
| `extends BaseEntity` | `id UUID PRIMARY KEY DEFAULT gen_random_uuid()` + `created_at`/`updated_at TIMESTAMPTZ NOT NULL DEFAULT now()` |
| `@ManyToOne ... @JoinColumn(name="x_id", nullable=false)` | `x_id UUID NOT NULL REFERENCES <tabela_alvo>(id)` (+ `ON DELETE CASCADE` p/ tenant/unit) |
| `@Enumerated(STRING) @Column(length=N)` | `VARCHAR(N)` + `CONSTRAINT chk_<tabela>_<campo> CHECK (<campo> IN (...))` com **todos** os valores do enum |
| `@Column(nullable=false)` | `NOT NULL` |
| `@Column(precision=P, scale=S)` BigDecimal | `DECIMAL(P,S)` |
| `OffsetDateTime` | `TIMESTAMPTZ` |
| `String` sem length | `TEXT` (ou `VARCHAR(N)` se houver `@Column(length=N)`) |
| `@Builder.Default status = X` | `DEFAULT 'X'` na coluna |

## Cuidados

- Colunas de filtro escopadas por unidade → índice composto `(unit_id, <campo>)`.
- Os valores do `CHECK` do enum devem casar **exatamente** com as constantes do enum Java.
- Alteração de coluna existente é migration nova e **destrutiva** — revise e confirme com o usuário.
