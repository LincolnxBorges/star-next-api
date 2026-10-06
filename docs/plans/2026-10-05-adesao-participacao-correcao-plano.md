# Correção: adesão e participação com significados trocados

> Status: **concluído e em produção** (2026-10-06) — api #82 (`43a51d0`, Fly release v38) e
> star-next-admin#35 (`3fcb996`), deploy coordenado em 2026-10-05; teste manual em prod aprovado pelo
> usuário. Pendências: ver **Ao fechar**. Decisões D1–D8 tomadas com o
> usuário nesta data. Sucede o [plano de precificação por tenant](2026-10-05-precificacao-por-tenant-plano.md),
> cujo modelo (taxa por tenant, snapshot na cotação, preço decidido no servidor) é mantido — muda o
> **significado** dos valores e **onde o desconto incide**.

## Contexto

O `CONTEXT.md` (seção Preço, corrigido na #81) é o alvo. O código usa os dois termos invertidos:

| Conceito (CONTEXT) | Definição correta | Como o código chama hoje | Onde |
|---|---|---|---|
| **Adesão** | valor **fixo**, cobrado uma vez na entrada; vem da regra de preço; **pode não existir** | `participationQuota` | `pricing_rules.participation_quota`, `quotations.participation_quota` |
| **Desconto de adesão** | % da operadora, **incide sobre a adesão fixa** | `adhesionDiscount` — mas incide sobre FIPE × taxa | `tenant_pricing_settings`, `quotations.adhesion_discount` |
| **Adesão com desconto** | adesão fixa × (1 − desconto) — é o que se cobra na entrada | `adesaoComDesconto` = FIPE × taxa × (1 − desconto) | `quotations.adesao_com_desconto` |
| **Participação** | % da FIPE pago pelo associado **no sinistro**; **sem desconto** | `adesao` = FIPE × `adhesionRate` | `quotations.adesao` |
| **Taxa de participação** | % da operadora, tenant-wide, snapshot na cotação | `adhesionRate` | `tenant_pricing_settings.adhesion_rate`, `quotations.adhesion_rate` |

Consequência prática hoje: o `ContractFinancialListener` lança a receita `ADESAO` com FIPE × 2% × 0,8
(a participação, descontada), e a adesão de verdade (o valor fixo da regra) **nunca é cobrada**.

Cálculo hoje (`PricingRuleService.calculatePricing`):

```
adesao            = FIPE × adhesionRate / 100
adesaoComDesconto = adesao × (1 − adhesionDiscount / 100)
participationQuota = rule.participationQuota   (repassado)
```

Cálculo alvo:

```
adhesionFee           = rule.adhesionFee                         (nulável)
adhesionFeeDiscounted = adhesionFee × (1 − adhesionDiscount/100) (null se adhesionFee null)
participationAmount   = FIPE × participationRate / 100           (estimativa; sem desconto)
```

Arredondamento igual ao atual: `HALF_UP`, 2 casas; desconto dividido com 4 casas.

## Decisões

| # | Pergunta | Decisão |
|---|---|---|
| D1 | Histórico (cotações/contratos/lançamentos já gravados) | **Só renomear.** Nada é recalculado; lançamentos `ADESAO` antigos ficam como foram gerados. |
| D2 | Default do desconto para operadora sem configuração | **0%** (era 20%). A taxa de participação default continua **2%** da FIPE. |
| D3 | O que a cotação guarda da participação | **Taxa (snapshot) + valor estimado** com a FIPE da cotação. Cobrança real no sinistro → backlog (S1). |
| D4 | Profundidade da renomeação | **Total** (colunas, entidades, DTOs, JSON, front), **deploy coordenado** api → admin, sem período de compatibilidade. |
| D5 | Regra sem adesão (`adhesionFee` nulo) na conversão | **Não gera lançamento `ADESAO`**; só a 1ª mensalidade. Desconto 100% com adesão presente continua gerando `ADESAO` R$ 0,00 (D5 do plano anterior). |
| D6 | Cotações antigas incoerentes na tela | **Sem tratamento** — não há cliente oficial; os dados existentes são de teste. |
| D7 | WhatsApp Flow publicado na Meta | **Ninguém usa em produção** — `flow-template.json` muda livremente; republicar fica no onboarding. |
| D8 | Operadoras que já salvaram configuração | **Mantém os valores**: a taxa salva vira taxa de participação (mesmo número); o desconto salvo passa a incidir sobre a adesão fixa. Aviso na tela. |

Decisões de nomenclatura (minhas, seguindo o padrão em inglês já usado em `monthlyFee`/`adhesionRate`
— contestar na revisão se preferir outro):

| Hoje | Alvo (Java / JSON) | Alvo (coluna) |
|---|---|---|
| `PricingRule.participationQuota` | `adhesionFee` | `pricing_rules.adhesion_fee` |
| `Quotation.participationQuota` | `adhesionFee` | `quotations.adhesion_fee` |
| `Quotation.adesaoComDesconto` | `adhesionFeeDiscounted` (**nulável**) | `quotations.adhesion_fee_discounted` |
| `Quotation.adesao` | `participationAmount` | `quotations.participation_amount` |
| `Quotation.adhesionRate` | `participationRate` | `quotations.participation_rate` |
| `Quotation.adhesionDiscount` | `adhesionDiscount` (igual) | igual |
| `TenantPricingSettings.adhesionRate` | `participationRate` | `tenant_pricing_settings.participation_rate` |
| `TenantPricingSettings.adhesionDiscount` | igual | igual |
| `AdhesionRates` (record) | `TenantPricingRates` | — |
| `PricingDefaults.ADHESION_RATE` / `ADHESION_DISCOUNT` (2 / 20) | `PARTICIPATION_RATE` / `ADHESION_DISCOUNT` (**2 / 0**) | — |
| `CreateQuotationRequest.participationQuota` (preço manual) | `adhesionFee` | — |

`FinancialEntryType.ADESAO` **não muda** — o nome já está certo; o que muda é o valor lançado.

## Plano de execução

Duas PRs de código (uma por repo) + uma de docs. A da API quebra o contrato JSON, então a ordem de
deploy é: **merge api → deploy → merge admin → deploy**, em sequência curta (D4). Sem cliente oficial, a
janela de minutos com tela quebrada é aceita.

### Fase 1 — Backend (`star-next-api`, uma PR) ✅ implementada

**O que ficou diferente do previsto:**
- `ContractResponse.PricingSummary` ganhou também `participationRate` (o contrato mostra a taxa do associado).
- `QuotationStatusChangedEvent` carrega `adhesionFeeDiscounted`, `participationAmount` e
  `participationRate` (a adesão cheia saiu: o e-mail nunca a mostrava).
- Flow: além de remover `adesao_raw`/`adesao_desconto_raw`, saíram `mensalidade_raw`, `participacao_raw`
  e `adesao_display` — nenhum era lido; o servidor recalcula na conclusão.
- Postman: removidos também `taxaAdesao`/`desconto` do corpo de criação de tenant (campos que não existem).
- Docs do repo (Fase 3) entraram nesta PR: aviso do `CONTEXT.md` removido, `CLAUDE.md` e
  `docs/ai-assistant-module.md` atualizados.
- Verificação: `./gradlew test` 706 testes, 0 falhas; E2E completo contra API local com Postgres efêmero
  (mesmo setup do CI): 35 passaram, 7 pulados (dependem de FIPE/S3 externos).

**D9 (2026-10-05):** o `PUT` da regra de preço era parcial e ignorava nulo — não havia como *remover* a
adesão de uma regra. Passou a ser **substituição completa** (categoria, faixa e mensalidade obrigatórias;
`adhesionFee` nulo = sem adesão). A tela de preços já manda o formulário inteiro.

Uma PR só porque `ddl-auto=validate` amarra migration e entidade, e a troca de nome sem a troca de
fórmula deixaria o código com nomes certos e cálculo errado. Commits na ordem abaixo para a revisão ler
em camadas.

**1.1 — Migration `V59__swap_adhesion_participation.sql`** (confirmar o N lendo o diretório)

```sql
-- pricing_rules: o valor fixo da regra é a ADESÃO
ALTER TABLE pricing_rules RENAME COLUMN participation_quota TO adhesion_fee;
ALTER TABLE pricing_rules RENAME CONSTRAINT chk_pricing_participation_non_negative
    TO chk_pricing_adhesion_fee_non_negative;

-- tenant_pricing_settings: o % da FIPE é a taxa de PARTICIPAÇÃO
ALTER TABLE tenant_pricing_settings RENAME COLUMN adhesion_rate TO participation_rate;
ALTER TABLE tenant_pricing_settings RENAME CONSTRAINT chk_tps_adhesion_rate TO chk_tps_participation_rate;

-- quotations
ALTER TABLE quotations RENAME COLUMN participation_quota TO adhesion_fee;
ALTER TABLE quotations RENAME COLUMN adesao TO participation_amount;
ALTER TABLE quotations RENAME COLUMN adesao_com_desconto TO adhesion_fee_discounted;
ALTER TABLE quotations ALTER COLUMN adhesion_fee_discounted DROP NOT NULL;  -- D5: regra sem adesão
ALTER TABLE quotations RENAME COLUMN adhesion_rate TO participation_rate;
```

Sem `UPDATE` (D1/D6). Comentário no topo explicando que linhas anteriores à V59 têm
`adhesion_fee_discounted` calculado pela fórmula antiga. Conferir antes os nomes reais das constraints
(`\d pricing_rules`, `\d tenant_pricing_settings`) e se há índice/view citando as colunas.

**1.2 — Pricing** (`pricing/`)
- `PricingRule`, `CreatePricingRuleRequest`, `UpdatePricingRuleRequest`, `PricingRuleResponse`:
  `participationQuota` → `adhesionFee` (continua opcional e `@PositiveOrZero`).
- `TenantPricingSettings`, `TenantPricingSettingsRequest/Response`, `TenantPricingSettingsService`:
  `adhesionRate` → `participationRate`; javadocs e mensagens de validação ("participationRate é
  obrigatório"…). `AdhesionRates` → `TenantPricingRates`.
- `PricingDefaults`: `PARTICIPATION_RATE = 2.00`, `ADHESION_DISCOUNT = 0.00` (D2).
- `PricingCalculationResult(monthlyFee, adhesionFee, adhesionFeeDiscounted, participationAmount,
  participationRate, adhesionDiscount)`.
- `PricingRuleService.calculatePricing(tenantId, monthlyFee, adhesionFee, fipeValue)` com a fórmula alvo.

**1.3 — Cotação e contrato**
- `Quotation` (entidade), `QuotationResponse.PricingSummary`, `ContractResponse.PricingSummary`,
  `QuotationService` (create, `resolvePricing`, mapeamentos), `ContractService`,
  `QuotationStatusChangedEvent`, `CreateQuotationRequest` (`participationQuota` → `adhesionFee`;
  javadoc da adesão "sempre FIPE × taxa" reescrito).
- `PublicQuotationService`, `WhatsAppFlowCompletionService`: só a renomeação do argumento.
- `Lead`: só o javadoc que cita os campos.

**1.4 — Financeiro** (`ContractFinancialListener`)
- `ADESAO` com `quotation.getAdhesionFeeDiscounted()`; **se nulo, não lança** (D5).
- Participação **não** gera receita na conversão (já não gera hoje; registrar no javadoc).
- Javadoc da classe: "taxas de adesão" → "taxa de participação e desconto de adesão".

**1.5 — Mensagens ao associado**
- `QuotationMessages.decision` / `NotificationService`: linhas do e-mail de aprovação:
  - "Adesão" = `adhesionFeeDiscounted` (omitida se nula);
  - "Mensalidade" (igual);
  - "Participação em caso de sinistro" = `"{taxa}% da FIPE (≈ R$ {participationAmount})"` — troca o
    rótulo "Participação de quota";
  - destaque "Para começar hoje" = adesão com desconto; **sem adesão, o destaque some**.
  - `statusMessage` (texto do WhatsApp/HSM): "Adesão X e mensalidade Y" → sem adesão, só mensalidade.
- `EmailContent`: javadoc que cita `participationQuota`.
- Conferir `EmailTemplateRenderTest` e os templates Thymeleaf (não citam os campos por nome, mas o
  render test sim).

**1.6 — WhatsApp Flow** (D7: muda livre)
- `WhatsAppFlowsExchangeService`: `adesao_display` = adesão fixa, `adesao_desconto_display` = com
  desconto (ou "Sem adesão"), novo `participacao_display` = "2% da FIPE (≈ R$ …)"; `*_raw` coerentes.
- `flow-template.json`: telas de resumo e confirmação mostram adesão com desconto **e** participação.
- `FlowCompletionData`: remover `adesao_raw`/`adesao_desconto_raw` (não são lidos — o servidor recalcula).

**1.7 — IA**
- `ConverterCotacaoResult.adesao` → `adhesionFeeDiscounted` (o que será cobrado; nulável) em
  `ConverterCotacaoTool`. Conferir descrição da tool e o eval set (`AiToolIsolationTest`).

**1.8 — Testes** (todos existentes, atualizar; nenhum novo arquivo exceto onde indicado)
- `PricingRuleServiceTest`: fórmula alvo — adesão fixa com desconto, adesão nula → desconto nulo,
  desconto 100% → R$ 0,00, participação = FIPE × taxa sem desconto, arredondamento.
- `TenantPricingSettingsServiceTest` (default 0% de desconto), `TenantPricingSettingsControllerTest`,
  `TenantPricingSettingsIntegrationTest`, `PricingRuleControllerTest`.
- `QuotationServicePricingTest`, `PublicQuotationServiceTest`, `WhatsAppFlowCompletionPricingTest`.
- `ContractFinancialListenerTest`: + caso "regra sem adesão não lança `ADESAO`".
- `FinancialAggregationIntegrationTest`, `BillingNotificationTargetsIntegrationTest`,
  `NotificationListenerWiringTest`, `EmailTemplateRenderTest`, `AiToolIsolationTest`.
- E2E: `e2e/03-quotation-flow.spec.ts` (regra com `adhesionFee`, asserts de `participationAmount` e
  `adhesionFeeDiscounted`), `e2e/06-public-funnel.spec.ts`.
- `./gradlew test` + E2E local (`API_URL=http://localhost:8080`).

**1.9 — Postman** (`docs/star-protecao-api.postman_collection.json`): 10 ocorrências.

**Revisão antes da PR:** `star-multitenant-review` (sem endpoint novo — esperado limpo) e
`/code-review`.

### Fase 2 — Front (`star-next-admin`, uma PR, merge **depois** do deploy da Fase 1) ✅ implementada (#35)

**O que ficou diferente do previsto:** o form de cotação do painel não tem preço manual (o fallback sem
regra só existe na API), então ali é só exibição — ganhou o campo de participação estimada. Na landing,
"Adesão com desconto" só aparece quando há desconto. `formatPercent`/`formatParticipation` foram para
`lib/formatters` (havia duas cópias locais). 419 testes verdes.

- **Tipos**: `star_protecao/types.ts` (3 blocos: lookup, cotação/contrato, settings),
  `star_web/lib/public-api.ts`, `star_protecao/ai-types.ts`, `api.ts`, `use-pricing-settings.ts`.
- **Tabela de preços da unidade** (`unit/configuracoes/precos.page.tsx`): coluna e campo "Adesão (R$)",
  **opcional** (hoje "Participação é obrigatória" — o CONTEXT diz que a adesão pode não existir); subtítulo
  "Mensalidade e adesão por categoria…".
- **Precificação da operadora** (`tenant/configuracoes/precificacao.page.tsx`): campos "Taxa de
  participação (% da FIPE)" e "Desconto da adesão (%)"; exemplo passa a ter FIPE **e** uma adesão fixa
  de exemplo; aviso de D8 ("o desconto agora incide sobre a adesão fixa da tabela de preços").
- **Form de cotação** (`quotation-form-sheet.tsx`): exibe Adesão, Adesão com desconto e Participação
  estimada vindos do lookup; o fallback manual (sem regra) pede `adhesionFee` em vez de participação.
- **Detalhes**: `cotacoes.$quotationId.page.tsx` (snapshot "X% da FIPE de participação · Y% de
  desconto na adesão"), `contratos.$contractId.page.tsx`.
- **Landing pública** (`landing/quote-form.tsx`): Adesão / Adesão com desconto / Participação em caso
  de sinistro (taxa + estimativa).
- **IA**: `ai/tool-cards/draft-cards.tsx`.
- **Testes**: `precificacao.test.tsx`, `precos.test.tsx`, `quote-form.test.tsx`,
  `quotation-form-schema.test.ts`, `draft-cards.test.tsx`, `use-pricing-settings.test.tsx`.
- Doc do repo: `docs/funil-cotacao-publica.md`.
- Remotion (`src/remotion/**`, 10 arquivos): peças de marketing com números ilustrativos — **fora desta
  PR**, ver S3.

### Fase 3 — Documentação (`star-next-api`, junto da Fase 1 ou PR curta depois)

- `CONTEXT.md`: remover o aviso ⚠️ "o código ainda usa… trocados".
- `CLAUDE.md` (api), seção "FIPE + pricing": "adesão = FIPE × taxa" → fórmula alvo; defaults 2% / 0%;
  "As taxas usadas ficam gravadas…" com os nomes novos; "próxima após V59".
- Este plano: status e "Ao fechar".
- Fora do git (como no plano anterior): `SOP/sop-onboarding-cliente.md`, `context/product_info.md`,
  skill `star-produto-protecao-veicular`, `docs/manual_configuracao_whatsapp.md` (republicar o Flow).

### Fase 4 — Verificação em produção ✅

Feito em 2026-10-05/06: health e smoke dos workflows de deploy verdes nos dois repos; as 2 máquinas da API
na release v38 (o boot com `ddl-auto=validate` confirma a V59); teste manual do usuário em prod pelo
painel e pela landing (taxas da operadora, faixa com e sem adesão, e-mail de aprovação, lançamento `ADESAO`
na conversão). O WhatsApp Flow não foi testado — ninguém o usa em produção (D7).

1. Após o deploy da api: `curl /actuator/health`; `flyway_schema_history` com V59 `success`.
2. Após o deploy do admin: criar uma cotação de teste por cada canal (painel, landing, e se houver
   número configurado, Flow) numa unidade com regra **com** e **sem** adesão; conferir valores na tela,
   no e-mail de aprovação e no lançamento `ADESAO` após converter.
3. Conferir o default: tenant sem linha em `tenant_pricing_settings` → desconto 0%.

## Riscos

| Risco | Mitigação |
|---|---|
| Janela entre deploy api e admin com telas quebradas | Sem cliente oficial (D4); fazer os dois merges em sequência. |
| Rename de constraint com nome diferente do esperado derruba a migration | Conferir nomes no banco local antes; Testcontainers roda a V59 no CI. |
| `adhesion_fee_discounted` nulo quebrar quem assume NOT NULL (e-mail, financeiro, IA, front) | Cada ponto listado acima tem tratamento explícito de nulo; testes de "regra sem adesão". |
| Resto de nome antigo esquecido | Ao fim da Fase 1: `grep -rniE 'adesao\|participationQuota\|adhesionRate' src e2e` deve sobrar só `FinancialEntryType.ADESAO`, textos ao usuário e migrations antigas. |
| E2E apontar para produção por padrão | Rodar sempre com `API_URL=http://localhost:8080`. |

## Backlog (fora do escopo)

- **S1** — Participação no sinistro: calcular o devido com a FIPE vigente × taxa do snapshot e registrar
  no financeiro (D3 deixou só a estimativa na cotação).
- **S2** — Cobrança recorrente de mensalidade (já citada no `ContractFinancialListener`).
- **S3** — Atualizar textos/números das peças Remotion (`star-protecao-admin/src/remotion/**`).
- Itens S1–S6 do plano anterior seguem válidos.

## Ao fechar

- [x] Fase 1 mergeada e deployada (V59 aplicada) — #82, `43a51d0`
- [x] Fase 2 mergeada e deployada — star-next-admin#35, `3fcb996`
- [x] Fase 3 (docs do repo) — aviso do `CONTEXT.md` removido (na PR da Fase 1)
- [x] Fase 4 — smoke em prod: painel e landing ok; Flow não testado (sem uso em prod, D7)
- [x] Docs fora do git atualizados (2026-10-06): `SOP/sop-onboarding-cliente.md`, `SOP/sop-cotacao.md`,
      `context/product_info.md`, skill e command `star-produto-protecao-veicular`
- [ ] Ao ativar o WhatsApp Flow para uma operadora: republicar o `flow-template.json` na WABA dela
- [ ] "Participação de quota" ainda aparece no léxico de marketing (`context/brand_guidelines.md`, skills
      `star-marca-voz` e `star-icp-empresas-protecao`) — decidir se vira só "participação"
