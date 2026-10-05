# Precificação configurável por tenant + correções do motor de preço

> Status: **concluído no backend** (2026-10-05). D4 = opção A, D5 = aceita desconto 100% (lançamento de
> adesão R$ 0,00 é gerado normalmente). Fases 1–3 mergeadas e em produção (#77, #78, #79); Fase 4 na
> star-next-admin#34 (aberta — CI cancelado pelo incidente do GitHub Actions de 2026-10-05, falta rodar
> de novo e mergear); Fase 5 nesta PR. Pendências em **Ao fechar**, no fim.

## Contexto

O cálculo da cotação vive em `PricingRuleService.calculatePricing`:

| Valor | Origem hoje |
|---|---|
| Mensalidade | `PricingRule.monthlyFee` (faixa FIPE × categoria × unidade) |
| Participação | `PricingRule.participationQuota` (valor fixo da faixa) |
| Adesão | `FIPE × 2%` — `PricingDefaults.TAXA_ADESAO`, constante |
| Adesão c/ desconto | `adesão × (1 − 20%)` — `PricingDefaults.DESCONTO`, constante |

`PricingDefaults` já recebe `tenantId` e o ignora: é o ponto de extensão previsto. Os valores
calculados são **gravados na `Quotation`** (`adesao`, `adesao_com_desconto`), e contrato, financeiro
(`ContractFinancialListener` → lançamento `ADESAO`), e-mail e WhatsApp leem de lá — então mudar a taxa
de um tenant **não altera cotações já emitidas**, só as próximas.

Consumidores de `calculatePricing` (todos via `VehicleLookupService.lookup`): painel
(`/vehicles/lookup`), landing pública (`PublicQuotationService`) e WhatsApp Flows
(`WhatsAppFlowsExchangeService`, `WhatsAppFlowCompletionService`). Mexer só no `PricingDefaults`
cobre os três.

## Achados (bugs e lacunas)

| # | Severidade | Achado | Onde |
|---|---|---|---|
| B1 | **P1** | Criação de cotação pelo painel **confia nos valores de preço do corpo** (`monthlyFee`, `participationQuota`, `adesao`, `adesaoComDesconto`, `fipeValue`), sem nenhuma validação (nem `@PositiveOrZero`). Qualquer papel com acesso ao `POST` — inclusive `SELLER` — pode gravar adesão 0, negativa ou maior que a cheia, e o `ContractFinancialListener` gera o contas-a-receber com esse valor. A landing pública já recalcula no servidor; o painel não. | `CreateQuotationRequest:37-41`, `QuotationService.create:127-131` |
| B2 | P2 | `participationQuota` aceita negativo na **criação** da regra (o update tem `@PositiveOrZero`, o create não), e o banco não tem `CHECK` para a coluna. | `CreatePricingRuleRequest:14`, `V21` (`chk_pricing_positive`) |
| B3 | P3 | `calculatePricing` **não tem nenhum teste** — a fórmula e o arredondamento `HALF_UP` não estão protegidos. Pré-requisito para mexer nela. | `PricingRuleServiceTest` só cobre sobreposição |
| B4 | P3 | `rangeMax` sem `@PositiveOrZero` no create (coberto indiretamente por `rangeMin < rangeMax`; só consistência). | `CreatePricingRuleRequest:12` |

Dado a revisar (não é bug de código): a regra `NORMAL` que casou o Etios 2014 tem **participação
R$ 10,00** — parece dado de teste. Conferir em produção com:

```sql
SELECT t.name, u.name, p.category, p.range_min, p.range_max, p.monthly_fee, p.participation_quota
FROM pricing_rules p JOIN units u ON u.id = p.unit_id JOIN tenants t ON t.id = p.tenant_id
WHERE p.is_active AND (p.participation_quota IS NULL OR p.participation_quota < 100)
ORDER BY t.name, u.name, p.category, p.range_min;
```

## Decisões

### D1 — Onde guardar a configuração ✅ recomendado: tabela própria

`tenant_pricing_settings` (1:1 com `tenants`), **linha opcional**: sem linha → defaults atuais
(2% / 20%). Assim nenhum tenant muda de comportamento no deploy e não precisa de backfill nem de
mexer no onboarding.

Alternativa descartada: colunas em `tenants` — a entidade já concentra branding, endereço, e-mail e
WhatsApp; preço é outro assunto e vai crescer (ver S2).

### D2 — Granularidade ✅ tenant-wide

Pedido explícito. Override por unidade fica fora; se vier, entra como coluna `unit_id` nulável na mesma
tabela, sem quebrar o contrato.

### D3 — Snapshot da taxa na cotação ✅ recomendado: sim

Gravar `adhesion_rate` e `adhesion_discount` usados na `Quotation` (colunas nuláveis — cotações antigas
ficam `NULL`). Sem isso, depois de uma troca de taxa ninguém consegue explicar por que duas cotações do
mesmo FIPE têm adesões diferentes.

### D4 ✅ — Como corrigir o B1: **opção A**

O formulário do painel deixa digitar preço quando o lookup não carrega (os campos só ficam `readOnly`
com `vehicleLoaded`), então "recalcular sempre via placa" quebraria o fallback manual.

| Opção | O que faz | Custo |
|---|---|---|
| **A (recomendada)** | Servidor **deriva** `adesao`/`adesaoComDesconto` do `fipeValue` com as taxas do tenant (ignora os do corpo). Se existir `PricingRule` para `unit+category+fipeValue`, `monthlyFee`/`participationQuota` vêm dela; se não existir, aceita os do corpo **só para OWNER/ADMIN/MANAGER**, com Bean Validation (`@PositiveOrZero`). | Fecha a manipulação da adesão e do SELLER; mantém o fallback manual para gestão. `fipeValue` continua vindo do corpo. |
| B | Servidor refaz o lookup completo pela placa (como a landing). | Fecha tudo, mas o painel perde o fallback manual quando PowerCRM/WDAPI caem. |
| C | Só Bean Validation + `adesaoComDesconto <= adesao`. | Barato, mas SELLER ainda escolhe o próprio preço. |

### D5 ✅ — Limites de validação das taxas: `[0, 100]`, desconto 100% aceito

Proposta: `adhesion_rate` em `[0, 100]`, `adhesion_discount` em `[0, 100]`, 2 casas decimais
(`NUMERIC(5,2)`), validados no DTO e em `CHECK` no banco. Desconto 100% gera adesão R$ 0,00 e um
lançamento `ADESAO` de valor zero no financeiro — **decidido: aceitar**, o listener não muda.

## Plano de execução

Cada fase é uma PR. **Migrations: próxima livre hoje é V56 — confirmar no diretório na hora**, a ordem
abaixo assume que as PRs entram em sequência.

### Fase 1 — Rede de segurança e correções pequenas ✅ mergeada (#77)

1. **Teste de caracterização de `calculatePricing`** (B3), antes de qualquer mudança:
   - FIPE 40.109,00 → adesão 802,18 / com desconto 641,74 (o caso da tela);
   - arredondamento `HALF_UP` na borda (ex.: FIPE que gere x,xx5);
   - `participationQuota` nula propaga nula.
2. **B2/B4**: `@PositiveOrZero` em `participationQuota` e `rangeMax` no `CreatePricingRuleRequest`;
   migration `V56__pricing_rules_participation_check.sql` com
   `CHECK (participation_quota IS NULL OR participation_quota >= 0)`.
   ⚠️ Antes de criar o `CHECK`, rodar `SELECT count(*) FROM pricing_rules WHERE participation_quota < 0`
   em prod — se houver linha, a migration falha no deploy.
3. Teste `@WebMvcTest` do 400 para participação negativa no create.

### Fase 2 — Taxa de adesão e desconto por tenant (backend) ✅ mergeada (#78)

> Como ficou: `PricingDefaults` virou classe de constantes; quem resolve as taxas é o
> `TenantPricingSettingsService.ratesFor(tenantId)` (um SELECT por cálculo), consumido pelo
> `PricingRuleService`. Guarda `validateTenantWideAccess`, como os templates HSM.

Skills: `star-jpa-entity` → `star-jpa-repository` → `star-rest-controller`.

1. **Migration `V57__create_tenant_pricing_settings.sql`**
   ```sql
   CREATE TABLE tenant_pricing_settings (
       id UUID PRIMARY KEY DEFAULT gen_random_uuid(),
       tenant_id UUID NOT NULL UNIQUE REFERENCES tenants(id) ON DELETE CASCADE,
       adhesion_rate NUMERIC(5,2) NOT NULL,
       adhesion_discount NUMERIC(5,2) NOT NULL,
       version BIGINT NOT NULL DEFAULT 0,
       created_at TIMESTAMPTZ NOT NULL DEFAULT now(),
       updated_at TIMESTAMPTZ NOT NULL DEFAULT now(),
       CONSTRAINT chk_tps_rate CHECK (adhesion_rate BETWEEN 0 AND 100),
       CONSTRAINT chk_tps_discount CHECK (adhesion_discount BETWEEN 0 AND 100)
   );
   ```
   (conferir `V38` para a convenção exata de `version` em `BaseEntity`.)
2. **Entidade `TenantPricingSettings`** em `pricing/domain/entity/` + repositório
   `findByTenantId(UUID)`.
3. **`PricingDefaults` passa a ler do banco** com fallback para as constantes atuais. Manter a
   assinatura `getTaxaAdesao(tenantId)` / `getDesconto(tenantId)` — `PricingRuleService` não muda.
   Melhor ainda: um único método que devolve as duas taxas, para uma ida ao banco por cotação.
4. **Endpoint tenant-wide** (mesmo formato dos templates HSM):
   `GET|PUT /api/v1/tenants/{tenantId}/pricing-settings`, `@PreAuthorize("hasAnyRole('OWNER','ADMIN')")`,
   `tenantAccessValidator.validateAccess(tenantId)`. `PUT` é **upsert** (cria a linha se não existir).
   `GET` sem linha devolve os defaults com `"customized": false`, para o front saber de onde vem.
   DTO com `@NotNull @DecimalMin("0") @DecimalMax("100") @Digits(integer = 3, fraction = 2)`.
5. **Testes**: service com taxa customizada e com fallback; `@WebMvcTest` (403 para MANAGER/SELLER,
   400 fora da faixa); teste de isolamento (tenant A não lê/grava o de B).
6. Rodar `star-multitenant-review` no diff antes da PR.

### Fase 3 — Snapshot e correção do B1 ✅ mergeada (#79)

> Como ficou: a decisão de preço mora em `QuotationService.resolvePricing`, chamada **antes** de criar
> associado/veículo, e vale para os três canais. `create` ganhou `manualPricingAllowed` (controller:
> OWNER/ADMIN/MANAGER/PLATFORM_ADMIN; landing e WhatsApp: `false`). `adesao`/`adesaoComDesconto` saíram
> do `CreateQuotationRequest`; `monthlyFee` ficou opcional (`@PositiveOrZero`), `fipeValue` `@Positive`.
> O E2E `03-quotation-flow` quebrou no CI exatamente por isso (banco efêmero sem regra → SELLER 400);
> corrigido no próprio spec (`e473cbb`): o `beforeAll` garante a regra, e entraram cenários de preço
> forjado, SELLER sem regra e OWNER com preço manual.

1. **Migration `V58`**: `ALTER TABLE quotations ADD COLUMN adhesion_rate NUMERIC(5,2), ADD COLUMN
   adhesion_discount NUMERIC(5,2)` (nuláveis). `PricingCalculationResult` ganha os dois campos;
   os três pontos que criam `Quotation` (painel, landing, WhatsApp Flows) os gravam.
   Expor em `QuotationResponse` para a tela de detalhe.
2. **B1 conforme D4** (opção A): `QuotationService.create` recalcula adesão a partir do `fipeValue`,
   busca a `PricingRule` e só aceita mensalidade/participação do corpo sem regra e para papel de
   gestão. Os campos `adesao`/`adesaoComDesconto` saem do `CreateQuotationRequest` (o front para de
   mandar). Testes: SELLER enviando adesão 0 → gravado o valor calculado; sem regra + SELLER → 400.
3. Verificar que landing e WhatsApp continuam iguais (testes existentes em
   `PublicQuotationServiceTest` cobrem o caminho público).

### Fase 4 — Front (`star-protecao-admin`, outro repo) ✅ implementada (star-next-admin#34, aberta)

> Como ficou: tela `/~/configuracoes/precificacao` (OWNER/ADMIN, menu Configurações → Precificação) com
> selo "Padrão da plataforma" e exemplo ao vivo; o form de cotação deixou de mandar
> `monthlyFee`/`adesao`/`adesaoComDesconto` e mostra o preço só leitura; o detalhe da cotação exibe a
> taxa aplicada quando há snapshot. **Correção do plano:** o form já bloqueava salvar sem lookup de
> placa bem-sucedido — o "fallback manual" do item 2 não existia na UI, então o 400 do SELLER sem regra
> não aparece no fluxo do painel. Bônus: a tela de resultado da landing mostrava "Participação R$ 0,00"
> para regra sem participação (`formatCurrency(null)`) — agora a linha some.
> A tabela de preços passou a dizer **"Categoria de preço"**, com a descrição de cada uma (Especial =
> carro de uso comercial): o cliente declara carro/utilitário/moto e o uso, e o sistema calcula.
> Ordem de deploy (front só depois da #79) já satisfeita — a #79 está em produção.

1. Tela de configuração de precificação do tenant (OWNER/ADMIN): taxa de adesão e desconto, mostrando
   "padrão" quando `customized = false` e um exemplo calculado ao vivo ("FIPE R$ 40.000 → adesão
   R$ 800,00 / com desconto R$ 640,00").
2. Formulário de cotação: com a Fase 3, adesão vira só leitura sempre (vem do servidor).
3. Detalhe da cotação: exibir a taxa/desconto aplicados quando o snapshot existir.

### Fase 5 — Documentação ✅ (esta PR)

- ✅ `star-protecao-api/CLAUDE.md`: fluxo FIPE + pricing com a taxa por tenant e o preço decidido no
  servidor; próxima migration após V58 (feito junto das Fases 2 e 3).
- ✅ `CONTEXT.md`: seção **Preço** (categoria declarada × categoria de preço, regra de preço,
  mensalidade, participação, adesão/taxa/desconto). Commitado na branch da #79 depois de ela já ter sido
  mergeada com o topo anterior (incidente do GitHub) — entra na `main` por esta PR.
- ✅ Coleção Postman: `GET|PUT /tenants/{t}/pricing-settings` na pasta 12; "Criar Cotação" sem campos de
  preço; `usageType: "PESSOAL"` → `PARTICULAR` (4 corpos davam 400 por enum inválido desde antes deste
  plano); faixa das regras de exemplo cobrindo o FIPE do exemplo de cotação.
- Fora de qualquer repositório git (`star-multi-tenant/` não é versionado), atualizados à parte:
  `SOP/sop-onboarding-cliente.md` (checklist de precificação) e `context/product_info.md` (módulo
  Cotação).

## Sugestões fora do escopo (backlog)

| # | Sugestão | Por quê |
|---|---|---|
| S1 | Corrigir os dados de participação (query acima) | R$ 10,00 numa cotação real vai para e-mail/WhatsApp do associado. |
| S2 | Limites FIPE por categoria configuráveis por tenant | Hoje fixos em `VehicleLookupService.FIPE_LIMITS` (180k/190k/450k/90k) — mesmo problema da taxa. Cabe na `tenant_pricing_settings`. |
| S3 | Participação como percentual da FIPE (opção por regra) | Decisão de produto: hoje é valor fixo da faixa; muitas operadoras cobram % da FIPE com piso. Não fazer sem validar com cliente. |
| S4 | Auditar alterações de taxa | Mudança de preço é sensível; verificar se o `audit` atual aceita eventos fora de transição de status. |
| S5 | Lock no `RoundRobinService.assignNextSeller` | O E2E `07-leads` deu 409 (optimistic lock em `sellers`) numa de quatro rodadas locais — concorrência no rodízio, não preço. Já era follow-up conhecido. |
| S6 | `fipeValue` e `category` do painel ainda vêm do corpo | Escopo da D4. Fechar exigiria refazer o lookup no `create` (custo: chamada externa por cotação). |

## Ao fechar

- **star-next-admin#34**: rodar de novo o CI (cancelado pelo incidente do GitHub Actions) e mergear.
- ✅ **Significado de negócio da participação** — decidido (2026-10-05): é o valor que o associado
  paga no sinistro. `CONTEXT.md`, `product_info.md` e a skill `star-produto-protecao-veicular`
  corrigidos (os dois últimos diziam "contribuição ao rateio do mutualismo").
- ✅ **Chave do Resend versionada** em `application-dev.properties:39` — removida; o
  `NoSecretDefaultsTest` quebra o build se uma propriedade sensível voltar a ter default. ⚠️ As duas
  chaves que já passaram pelo histórico (`re_WG7n…` e `re_DBtB…`) precisam ser **revogadas no painel
  da Resend** — tirar do código não as invalida.
