# Pixel por unidade — spec para o `star-protecao-api`

> **Data:** 2026-08-08 · **Status:** ✅ **IMPLEMENTADO** (2026-08-08, migration V52)
> Registro da execução: seção *Fase 3B* em `2026-08-07-landing-plano-execucao-skills.md`.
> **Origem:** decisão do usuário na execução do Bloco A (front) da Fase 2.
> **Repo alvo:** `star-protecao-api`. O front não pode fazer isto sozinho.

## Decisão

`metaPixelId` / `gaMeasurementId` passam a ser **por unidade**, com o tenant como fallback —
mesmo padrão já usado para `phone`/`email` na Fase 2.5.

**Por quê:** cada filial pode rodar o próprio anúncio, e hoje as cinco unidades de uma rede
compartilham um pixel só. Sem separação, o custo por lead de cada filial fica indistinguível e o
público de remarketing mistura cidades diferentes.

## O que muda

| # | Onde | Mudança |
|---|---|---|
| 1 | `Unit` (entidade) | `metaPixelId` (`VARCHAR(32)`), `gaMeasurementId` (`VARCHAR(32)`), nuláveis |
| 2 | migration | ✅ **V52** (`V52__add_ad_pixels_to_units.sql`) |
| 3 | `UnitResponse` | expor os dois campos (o painel precisa ler para editar) |
| 4 | `CreateUnitRequest` / `UpdateUnitRequest` | aceitar os dois, com `@Size(max = 32)`; **string vazia limpa**, como `phone`/`email` |
| 5 | `UnitService.update` | `if (request.metaPixelId() != null) unit.setMetaPixelId(blankToNull(...))` — idem GA |
| 6 | `PublicQuotationService.getUnitBySlug` | `AnalyticsInfo` passa a resolver **unidade → tenant**, no mesmo formato do fallback de contato |

O `LandingResponse.AnalyticsInfo` **não muda de forma** — continua `{ metaPixelId, gaMeasurementId }`.
Só muda de onde o valor vem. Por isso o front já está pronto para o passo 6 sem nenhuma alteração:
a landing lê `analytics.*` e não sabe (nem precisa saber) qual nível respondeu.

## Regra do fallback

**Resolver no servidor, nunca no front.** É a mesma decisão registrada na Fase 2.5:

> "se fosse do front, cada tela que exibisse contato precisaria lembrar da regra, e uma delas
> esqueceria."

```java
new AnalyticsInfo(
    unit.getMetaPixelId() != null ? unit.getMetaPixelId() : tenant.getMetaPixelId(),
    unit.getGaMeasurementId() != null ? unit.getGaMeasurementId() : tenant.getGaMeasurementId())
```

## ✅ O que o front faz depois — **FEITO** (2026-08-08)

1. ✅ `Unit` em `types.ts` ganhou os dois campos.
2. ✅ Card "Medição de anúncios desta unidade" em `/$unitSlug/configuracoes/landing`, com as mesmas
   validações de formato da tela da operadora (Meta só dígitos, GA4 com `G-`).
3. ✅ `/~/configuracoes` virou "Medição de anúncios (**padrão da operadora**)", apontando que cada
   filial pode sobrescrever.

Como previsto, nada mudou no contrato público.

### O que ficou diferente do previsto

- **"Vazio" era ambíguo e virou explícito.** Um campo de pixel em branco não distingue "não anuncio"
  de "herdo da operadora" — e as duas coisas levam a decisões opostas. Cada campo mostra qual dos dois
  é, com o valor herdado à vista (`Em branco: herda o da operadora (111…).`), ou avisa quando nenhum
  dos dois níveis tem pixel e nada será carregado. O `placeholder` também passou a ser o valor da
  operadora, não um exemplo genérico.
- **A herança é por campo, e a tela diz isso** — dá para ter Meta próprio e continuar no GA da
  operadora.
- **O contato do tenant voltou a ser editável** em `/~/configuracoes`. Ele tinha nascido como `<dl>`
  somente-leitura por causa do bug do `TenantService.update`; com o bug corrigido, o motivo sumiu. O
  teste que afirmava "é somente leitura porque o PUT descarta" foi substituído por um que verifica
  que o valor **chega na mutation**.
- **Teste novo em `landing.test.tsx`**, que não existia para essa tela.

### Achado colateral (não corrigido)

`landing.page.tsx:275` emite `Base UI: A component that acts as a button expected a native <button>`.
É **pré-existente** — reproduzido com as mudanças desta etapa revertidas — e mora em código ainda não
commitado da sessão do front, então ficou para quem o escreveu.

## Não confundir com o bug do `TenantService.update`

> ✅ **CORRIGIDO** junto com esta spec. O descarte era maior do que o relatado: **14** dos 22 campos do
> `UpdateTenantRequest`, não 2. `applyOwnerEditableFields` virou trecho compartilhado; `customDomain` e
> `active` seguem exclusivos do PLATFORM_ADMIN, agora marcados no DTO. O painel pode voltar a expor o
> contato do tenant como editável.

Achado na mesma sessão, **independente desta spec** e mais urgente:

`PUT /api/v1/tenants/{id}` (OWNER) persiste apenas `name`, `logoUrl`, `primaryColor`, pixel e
WhatsApp. `phone` e `email` existem no `UpdateTenantRequest`, o endpoint responde **200**, e os
valores são **silenciosamente descartados** — só o `adminUpdate` (PLATFORM_ADMIN) os grava.

Reproduzido contra a API local:

```
PUT /api/v1/tenants/{id}  {"phone":"(15) 3222-1000","metaPixelId":"1234567890"}  → 200
GET /api/v1/tenants/{id}  → metaPixelId="1234567890"  ✅   phone=null  ❌
```

**Correção:** mover as linhas de `phone`/`email` (e decidir sobre `cnpj`/`address*`/`customDomain`)
do `adminUpdate` para um trecho compartilhado com o `update` — ou documentar no DTO que esses campos
são exclusivos do admin. Enquanto não for decidido, o painel expõe o contato do tenant como
**somente leitura**, para não mentir ao usuário.
