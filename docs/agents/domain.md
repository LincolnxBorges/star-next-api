# Documentação de domínio

Como as engineering skills devem consumir a documentação de domínio deste repo ao explorar o código.

## Antes de explorar, leia

- **`CONTEXT.md`** na raiz do repo, ou
- **`CONTEXT-MAP.md`** na raiz, se existir: ele aponta para um `CONTEXT.md` por contexto. Leia cada um
  que for relevante ao tema.
- **`docs/adr/`**: leia as ADRs que tocam a área em que você vai mexer. Em repos multi-contexto,
  confira também `src/<contexto>/docs/adr/` para decisões locais àquele contexto.

Se algum desses arquivos não existir, **siga em silêncio**. Não sinalize a ausência; não sugira
criá-los antecipadamente. A skill `/domain-modeling` (alcançada via `/grill-with-docs` e
`/improve-codebase-architecture`) os cria sob demanda, quando um termo ou uma decisão de fato
precisa ser resolvido.

## Estrutura de arquivos

Este repo é **single-context**:

```
/
├── CONTEXT.md
├── docs/adr/
│   ├── 0001-<decisao>.md
│   └── 0002-<decisao>.md
└── src/
```

Repos multi-contexto (sinalizados por um `CONTEXT-MAP.md` na raiz) mantêm um `CONTEXT.md` por
contexto sob `src/<contexto>/`, com as ADRs daquele contexto em `src/<contexto>/docs/adr/` e as
decisões de sistema na `docs/adr/` da raiz. Este repo **não** usa esse layout.

## Use o vocabulário do glossário

Quando sua saída nomear um conceito de domínio (título de issue, proposta de refactor, hipótese,
nome de teste), use o termo como definido no `CONTEXT.md`. Não escorregue para sinônimos que o
glossário evita explicitamente.

O vocabulário do projeto já está parcialmente travado no `CLAUDE.md` (Star Next, Associado/Protegido,
Operadora/Associação, Tenant/Unit, Cotação/Contrato/Sinistro) — trate esses termos como vinculantes
até que o `CONTEXT.md` diga o contrário. O backlog e a documentação deste repo são em PT-BR: escreva
títulos de issue, hipóteses e nomes de conceito em PT-BR, mantendo em inglês apenas os identificadores
de código (classes, métodos, enums, colunas).

Se o conceito de que você precisa ainda não está no glossário, isso é um sinal: ou você está
inventando uma linguagem que o projeto não usa (reconsidere), ou existe uma lacuna real (anote para
a `/domain-modeling`).

## Sinalize conflitos com ADRs

Se sua saída contradiz uma ADR existente, explicite isso em vez de sobrescrever em silêncio:

> _Contradiz a ADR-0007 (event-sourced orders), mas vale reabrir porque…_
