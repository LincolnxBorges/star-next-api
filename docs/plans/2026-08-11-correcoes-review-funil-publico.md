# Correções do review do funil de cotação público

> **Data:** 2026-08-11 · **Status:** Lacunas 1 e 2 ✅ corrigidas (2026-08-11) · falta o
> `star-multitenant-review` no diff das correções e os dois pré-requisitos de lançamento
>
> **Origem:** auditoria `star-multitenant-review` do diff `main...HEAD` da branch
> `feat/landing-cotacao-publica` (15 commits, ~78 arquivos, migrations V48–V52).
> **Veredito da auditoria:** *aprovar com ressalvas* — nenhuma violação de isolamento multi-tenant
> nem de RBAC; duas lacunas de código e dois pré-requisitos de lançamento.
>
> **Design:** [`2026-08-04-landing-cotacao-publica-design.md`](2026-08-04-landing-cotacao-publica-design.md)
> **Plano de execução das fases:** [`2026-08-07-landing-plano-execucao-skills.md`](2026-08-07-landing-plano-execucao-skills.md)
>
> ⚠️ **Nenhum item aqui toca no desvio deliberado do `PublicController`.** Ele continua `permitAll`,
> sem `validateAccess` e sem `@PreAuthorize`, e isso foi **reconfirmado como correto** pela auditoria:
> o isolamento real acontece na resolução por par `(tenantId, unit)` no `PublicQuotationService`.
> Não adicione `validateAccess` ali — quebra o funil.

## O que a auditoria confirmou como já correto

Registrado porque delimita o escopo deste plano: o que **não** está aqui é porque foi verificado e
passou, não porque foi esquecido.

- Os três handlers do `LeadController` chamam `validateUnitAccess` e têm `@PreAuthorize`; `SELLER` é
  contido por `ownedBySeller` tanto na listagem quanto no `findLeadScopedOrThrow`.
- `findActiveBySlugAndActiveTenant` / `findActiveByIdAndActiveTenant` resolvem sempre pelo par
  `(tenantId, unit)` com `u.active AND t.active`; os finders antigos sem tenant foram **removidos**.
- Migrations V48–V52 batem campo a campo com as entidades; sequência sem buraco (**próxima: V53**).
- `TrafficOrigin`: `source` nunca vem do corpo — é decidido pelo endpoint.
- Eventos publicados dentro da transação, consumidos em `AFTER_COMMIT` + `@Async`, com campos
  materializados (nada de LAZY nem de `TenantContextHolder` fora da thread).
- `LandingResponse` é allowlist campo a campo — a entidade `Tenant` nunca é serializada.

---

## Lacuna 1 — 🔴 P0 · Freio do funil contornável por encoding no path

> ✅ **Corrigida em 2026-08-11.** `PublicRateLimitFilter` passou a classificar sobre segmentos
> decodificados (`funnelSegments`, via `PathContainer` + `valueToMatch()`); `FUNNEL_PREFIX` virou
> `FUNNEL_PREFIX_SEGMENTS`. Os 4 testes novos do `PublicRateLimitFilterTest` foram rodados contra o
> filtro **antigo** e falharam os 4 — depois passaram com a correção. `./gradlew build` all-green.
> Divergência do plano: o 5º teste (regressão do webhook do WhatsApp) já existia
> (`whatsappWebhookIsNeverThrottled`) e não foi duplicado.

### O problema

`PublicRateLimitFilter` decide **o que filtrar** (`shouldNotFilter:109`) e **como classificar**
(`classify:170–206`) comparando `request.getRequestURI()` — a URI **crua, não decodificada** — contra
literais: `"/api/v1/public/tenants/"`, `"units"`, `"vehicles"`, `"lookup"`, `"quotations"`, `"cep"`.

O Spring MVC roteia com `PathPatternParser` (default no Boot 4; nenhum
`spring.mvc.pathmatch.matching-strategy` sobrescreve isso no `application.properties`), que casa
contra o `valueToMatch()` de cada segmento — **percent-decodificado e sem matrix params**. As duas
visões do mesmo path divergem, e é nessa fresta que o freio some.

### Como falha na prática

```
POST /api/v1/public/tenants/{t}/units/{u}/vehicles/looku%70
```

O Spring decodifica `%70` → `p`, casa `@PostMapping("/units/{unitId}/vehicles/lookup")` e executa o
lookup normalmente. O filtro vê a string `looku%70`, não casa com nenhum dos três endpoints,
`classify` devolve `null` e a requisição passa por `filterChain.doFilter` **sem consumir balde
nenhum**. Variantes equivalentes:

| Forma | Efeito |
|---|---|
| `vehicles/lookup;x=1` | matrix param é removido no roteamento, não na comparação do filtro |
| `/api/v1/public/tenant%73/...` | escapa já no `shouldNotFilter` — o filtro nem roda |
| encoding no slug/unitId | `unitKey` sai do path cru → fragmenta a chave do eixo por unidade |

**Impacto:** acesso anônimo e ilimitado ao lookup de placa — **duas APIs pagas por chamada**
(PowerCRM + WDAPI FIPE) e consulta veicular gratuita de qualquer placa do Brasil. Os dois eixos caem
juntos (IP e unidade), porque nenhum é consumido. Não é vazamento entre tenants; é a derrubada do
gate G3, que é o controle compensatório declarado do `permitAll`.

### Correção

Classificar sobre **o mesmo path que o Spring usa para rotear**. O primitivo certo é o `PathContainer`
com decodificação **por segmento**:

```java
// esboço — confirmar a assinatura contra a versão do Spring no build.gradle.kts
PathContainer path = PathContainer.parsePath(request.getRequestURI()); // Options.HTTP_PATH
List<String> segments = path.elements().stream()
        .filter(PathContainer.PathSegment.class::isInstance)
        .map(e -> ((PathContainer.PathSegment) e).valueToMatch())
        .toList();
```

`shouldNotFilter` e `classify` passam a operar sobre `segments`. A aplicação **não tem
`server.servlet.context-path`** (verificado), então `getRequestURI()` já é o path da aplicação — se
isso mudar um dia, o prefixo precisa ser recortado antes.

> ⚠️ **Não** resolva com `UrlPathHelper.getPathWithinApplication(...)` seguido de `split("/")`. Isso
> decodifica a string inteira **antes** de fatiar: um `%2F` no slug vira separador, os índices dos
> segmentos deslizam, `classify` devolve `null` e o buraco reabre por outro caminho. A decodificação
> tem de ser por segmento, que é a semântica do `PathPatternParser`.

Alternativa considerada e **descartada**: rejeitar com 400 todo path que contenha `%` ou `;` sob o
prefixo do funil. É mais simples, mas transforma o filtro em validador de rota (trabalho que o
Javadoc diz explicitamente não ser dele) e quebraria um slug legítimo que precisasse de encoding.

### Testes a acrescentar (`PublicRateLimitFilterTest`)

Hoje **nenhum** teste cobre path encodado — foi o que deixou a fresta passar.

1. `looku%70` consome o mesmo balde que `lookup` (o teste que falha hoje).
2. `lookup;x=1` idem.
3. `/api/v1/public/tenant%73/...` **é** filtrado (não escapa do `shouldNotFilter`).
4. Slug com caractere encodado resolve para a **mesma** chave do eixo por unidade que a forma crua.
5. Regressão: `/api/v1/public/whatsapp/**` continua fora do filtro (não pode virar 429 para a Meta).

### Skill aplicável

**Nenhuma.** É filtro de infraestrutura em `shared/infrastructure/` — fora do escopo de
`star-rest-controller` (controller) e de `star-module-scaffold` (módulo de domínio). Código escrito à
mão, revisado com `star-multitenant-review` no fim.

---

## Lacuna 2 — 🟡 P1 · DTO público limita UTM mas não os campos de texto livre

> ✅ **Corrigida em 2026-08-11.** Duas divergências do que este plano previa, ambas achadas na
> conferência que a própria seção mandava fazer:
>
> 1. **`complement`, `neighborhood` e `city` são `@Size(max = 100)`, não 255.** A tabela abaixo parte
>    de `leads`, mas o mesmo payload tem duas saídas: cotável vira `customer_addresses`, onde as três
>    colunas são `VARCHAR(100)` (V13). O teto tem de ser o **menor dos dois destinos** — usar os 255 de
>    `leads` deixaria o 409 vivo no caminho da cotação e faria o limite efetivo depender do resultado
>    do lookup. Os demais campos batem com a tabela (`plate` confere via `Vehicle.plate`, `length = 8`).
> 2. **Não existe `@WebMvcTest` neste repositório** (zero ocorrências), então a suíte de web layer não
>    foi criada no molde da `star-rest-controller`: os limites viraram casos no `RequestValidationTest`
>    (precedente exato da casa para "409 do banco vira 400 da validação") e o corte *antes* do service
>    virou `PublicControllerValidationTest`, com `MockMvcBuilders.standaloneSetup` +
>    `GlobalExceptionHandler` e `verifyNoInteractions(publicQuotationService)`.
>
> 6 dos 7 testes novos foram rodados contra o DTO **antigo** e falharam (o 7º é a guarda de regressão
> do teto dos UTM, que já existia e passa dos dois lados). `./gradlew build` all-green.
>
> ⚠️ **O caso do `e2e/06-public-funnel.spec.ts` (Caso 6) foi escrito mas NÃO foi executado** — o repo
> não tem `node_modules` e a suíte precisa da API de pé. Rodar antes do go-live.

### O problema

`PublicQuotationRequest:16–26`. Os cinco UTM têm `@Size(max = 100)` com justificativa explícita no
comentário ("sem teto, um endpoint ANÔNIMO aceitaria megabytes por campo"). O raciocínio está certo
e **não foi aplicado aos vizinhos**: `customerName`, `customerEmail`, `customerPhone`, `cep`,
`street`, `number`, `complement`, `neighborhood`, `city`, `state` e `plate` têm apenas `@NotBlank`,
e caem em colunas `VARCHAR(255)` / `VARCHAR(20)` / `VARCHAR(9)` / `VARCHAR(8)` / `VARCHAR(2)`
(`V48__create_leads.sql` e as equivalentes de `customers`).

### Como falha na prática

Um `customerName` de 1 MB passa a validação → `VehicleLookupService.lookup` é chamado, **queimando as
duas APIs pagas** → só então o insert estoura `DataIntegrityViolationException` → 409. É o caminho
mais barato para gastar crédito de API por requisição, e ele consome **um** balde só.

O caso benigno é pior de diagnosticar: o visitante que digita `SPO` no campo de UF recebe
`409 "Registro já existe ou restrição violada"` em vez de `400` dizendo qual campo está errado.

### Correção

Espelhar no record os limites da coluna, exatamente como já foi feito nos UTM:

| Campo | Limite | Coluna |
|---|---|---|
| `customerName`, `customerEmail`, `street` | `@Size(max = 255)` | `VARCHAR(255)` |
| ~~`complement`, `neighborhood`, `city`~~ → **100** | `@Size(max = 100)` | `VARCHAR(100)` em `customer_addresses` (255 em `leads` — vale o menor) |
| `customerPhone`, `number` | `@Size(max = 20)` | `VARCHAR(20)` |
| `cep` | `@Size(max = 9)` | `VARCHAR(9)` |
| `plate` | `@Size(max = 8)` | `VARCHAR(8)` |
| `state` | `@Size(max = 2)` | `VARCHAR(2)` |

Conferir os `length` reais em `Customer`/`CustomerAddress` antes de fixar os de contato e endereço —
a tabela acima parte de `leads`, e divergência entre os dois caminhos vira 409 num e 400 no outro.

**Fora de escopo deliberado:** validar *formato* (regex de placa, de CEP, de telefone) neste passo.
É outra decisão de produto — quanto o funil rejeita na entrada versus quanto ele aceita e o vendedor
corrige depois — e misturá-la aqui esconderia a correção de tamanho, que é mecânica.

### Testes

Estender `PublicQuotationServiceTest` / a suíte de web layer do `PublicController`: campo acima do
limite devolve **400 com o nome do campo**, e o `VehicleLookupService` **não é invocado** (verificar
com `verifyNoInteractions` — é o ponto todo da correção). Acrescentar um caso ao
`e2e/06-public-funnel.spec.ts`.

### Skill aplicável

`star-rest-controller` cobre o padrão de DTO `record` + `@Valid` + teste `@WebMvcTest` — usar pelo que
ela acerta, com o desvio já documentado do controller público.

---

## Pré-requisitos de lançamento (não são código do backend)

Levantados na auditoria como ressalvas. Não bloqueiam merge da branch; **bloqueiam a landing ir ao ar
em domínio público.**

### 3. Consentimento LGPD antes do disparo do pixel

`V49`/`V52` e o Javadoc de `Tenant.metaPixelId` já registram: pixel de terceiro grava cookie, então o
banner de consentimento deixa de ser opcional e vira requisito de lançamento — **sem banner, não sobe
pixel**. O backend já entrega `analytics.metaPixelId`/`gaMeasurementId` resolvidos com o fallback
unidade → operadora; o que falta é o front bloquear o disparo até o aceite.

**Onde:** `star-protecao-admin` (landing). **Rastrear em:** `star-protecao-admin/docs/funil-cotacao-publica.md`.

### 4. Verificação de domínio na Resend por tenant

O `PUT /tenants/{id}` do OWNER passou a aceitar `emailFromAddress`/`emailFromName` — antes só
`PLATFORM_ADMIN`. A injeção de header está barrada nas duas pontas (`@Pattern` no `UpdateTenantRequest`
+ `stripHeaderUnsafe` em `EmailService:76`), então **não há achado de código**. Resta confirmar em ops
que a Resend exige domínio verificado por tenant; se não exigir, um OWNER pode declarar um `from` de
domínio alheio.

**Ação:** conferir a configuração da conta Resend. Se a verificação não for por domínio, abrir item
separado — a mitigação é de produto (allowlist de domínios por tenant), não deste plano.

---

## Ordem de execução

```
1. Lacuna 1 (P0)  ──►  2. Lacuna 2 (P1)  ──►  3. star-multitenant-review no diff das correções
                                                    │
                       4. LGPD + Resend (paralelo, fora do backend, antes do go-live)
```

A Lacuna 1 vem primeiro por ser a única que degrada uma garantia de segurança já anunciada no código.
As duas são independentes — arquivos diferentes, sem conflito — e cabem no mesmo commit apenas se a
mensagem separar as duas coisas; preferível **um commit por lacuna**, no padrão da branch.

Ao fechar: rodar `./gradlew build` (Testcontainers) e `API_URL=http://localhost:8080 npx playwright
test e2e/06-public-funnel.spec.ts e2e/07-leads.spec.ts`.

## Reservado — achados da auditoria Fable 5

Uma auditoria multi-agente independente do mesmo diff está prevista (prompt em
`scratchpad/prompt-review-fable-landing.md`), com escopo mais largo: concorrência, N+1, cobertura de
teste, cache de CEP, XSS de segunda ordem via pixel/UTM. Os achados que sobreviverem à verificação
entram **nesta seção**, com a mesma estrutura (problema → falha concreta → correção → teste), e o
cruzamento com o relatório acima é o que descarta falso-positivo dos dois lados.
