# Correções do review do funil de cotação público

> **Data:** 2026-08-11 · **Status:** Lacunas 1, 2 e 3 ✅ corrigidas (a 3 em 2026-08-12) · review do
> diff ✅ **aprovado** · **backend do funil fechado**. Abertos: rodar o e2e (faltam credenciais) e os
> pré-requisitos de lançamento — sendo que o **item 3 (LGPD) parece já implementado no front**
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

> ⚠️ O review do passo 3 mostrou que isto **não é só uma decisão de produto pendente**: as regras de
> formato já existem no código e simplesmente não rodam neste caminho — ver a **Lacuna 3**, logo abaixo.

### Testes

Estender `PublicQuotationServiceTest` / a suíte de web layer do `PublicController`: campo acima do
limite devolve **400 com o nome do campo**, e o `VehicleLookupService` **não é invocado** (verificar
com `verifyNoInteractions` — é o ponto todo da correção). Acrescentar um caso ao
`e2e/06-public-funnel.spec.ts`.

### Skill aplicável

`star-rest-controller` cobre o padrão de DTO `record` + `@Valid` + teste `@WebMvcTest` — usar pelo que
ela acerta, com o desvio já documentado do controller público.

---

## Lacuna 3 — 🟡 P1 · As regras de formato existem, mas não rodam no funil público

> **Origem:** `star-multitenant-review` do diff das correções (passo 3, 2026-08-11) — não estava na
> auditoria original. **Pré-existente**: não foi introduzido pelas Lacunas 1 e 2.
>
> ✅ **Corrigida em 2026-08-12**, pela saída 1 (espelhar as constraints no DTO público). O que a
> execução acrescentou ao que estava escrito aqui:
>
> 1. **A decisão de produto foi resolvida por evidência, não por preferência.** A landing
>    (`star-protecao-admin`, `quote-form-schema.ts`) já valida **as mesmas regras** no zod — placa com
>    o padrão idêntico ao `PlacaValidator`, telefone 10–11 dígitos, CEP 8 dígitos. Ou seja: o trade-off
>    "rigor × lead perdido" não existe, porque o visitante real já é barrado antes, inline e com
>    mensagem melhor. Quem passa a ser recusado é só quem nunca abriu o formulário. Adotadas as cinco.
> 2. **`@UF` foi o único ponto em que o servidor ficou mais estrito que a landing**, que só conferia
>    tamanho 2 — `XX` passava no site e voltava como 400 da API. ✅ **Alinhado** no front em 2026-08-12
>    (`star-protecao-admin`, `cb31be9`): o zod passou a exigir uma das 27 siglas do `UFValidator`, e o
>    visitante recebe o erro inline em vez do 400. `tsc -b`, 47 testes de landing e eslint verdes.
> 3. **Achado extra, corrigido junto — e mais grave que o resto da lacuna.** `PublicQuotationService`
>    decidia o e-mail-placeholder com `!= null`. A landing manda `null` quando o campo fica vazio, mas
>    um chamador direto manda `""`, que passava batido e virava o **e-mail fixo** que o placeholder
>    existe para evitar: o `findOrCreateByEmail` casava o **mesmo `Customer`** a cada chamada e leads
>    distintos colapsavam num associado só, com cotações de pessoas diferentes penduradas nele. Trocado
>    por `firstNonBlank`, que já existia no arquivo.
> 4. Os testes de tamanho da Lacuna 2 passaram de `singleElement()` para o helper `rejectsOnly(...)`:
>    um campo agora pode reprovar em duas constraints ao mesmo tempo (`"SPO"` viola `@Size` **e** `@UF`),
>    e o que importa é que nenhum outro campo entre na conta.
> 5. As mensagens dos validadores custom são em inglês (`"Invalid license plate"`) — pré-existente,
>    herdado do caminho autenticado. Sem impacto prático: a landing nunca deixa o visitante chegar lá.
>
> `./gradlew build` all-green; as quatro regras verificadas contra a API local. ⚠️ O **Caso 7** do
> `e2e/06-public-funnel.spec.ts` foi escrito mas **não rodado** (mesma falta de credenciais do Caso 6).

### O problema

O plano tratou "validar formato" como decisão de produto adiada. É mais que isso: **as regras já estão
escritas e não são executadas neste caminho.**

- `CreateQuotationRequest:20,21,26` — `@Email` em `customerEmail`, `@Phone` em `customerPhone`,
  `@Placa` em `plate`.
- `CreateCustomerAddressRequest:9,15` — `@CEP` em `cep`, `@UF` em `state` (e os `@Size` que a Lacuna 2
  espelhou).

Nenhuma dispara quando a origem é a landing. Bean Validation em parâmetro de método só roda com
validação de método ativada, e **não existe um único `@Validated` neste projeto** (grep: zero
ocorrências); `QuotationService.create:72` e `LeadService.capture:69` também não têm `@Valid` no
parâmetro. Logo, essas anotações só valem onde um `@Valid` de controller as aciona — no
`QuotationController` autenticado. O `PublicQuotationService` constrói os dois DTOs **em código**
(`:117-139` e `:169-173`), e a validação é pulada inteira. `CaptureLeadRequest` sequer tem constraints.

### Como falha na prática

Duas portas de entrada para o mesmo dado, com regras diferentes:

| Entrada | Placa `XX`, CEP `1`, UF `SPO` |
|---|---|
| `POST /tenants/{t}/units/{u}/quotations` (autenticado) | 400 — `@Placa`/`@CEP`/`@UF` reprovam |
| `POST /public/tenants/{t}/units/{u}/quotations` (landing) | aceito e persistido |

O caso que custa dinheiro é a placa: ela é malformada, mas o funil a envia mesmo assim ao
`VehicleLookupService` — **gastando as duas APIs pagas** para receber um "não encontrado" que um regex
teria respondido de graça. É o mesmo vetor de custo da Lacuna 2, por outra porta: lá o payload era
grande demais, aqui é malformado.

O resto vira sujeira de dados que só aparece no painel: UF inválida em `customer_addresses`, CEP que
nunca vai casar com o autopreenchimento, e-mail que o Resend recusa no envio.

### Correção

Duas saídas, e a escolha é de produto — **decidir antes de codar**:

1. **Espelhar as constraints no `PublicQuotationRequest`** (recomendado). Mesmo movimento da Lacuna 2:
   as anotações vão para onde o `@Valid` do controller realmente roda. Local, sem raio de ação fora do
   funil, e o 400 sai antes do lookup pago. Custo: a regra fica escrita em dois DTOs — mitigável
   reusando os validadores custom que já existem (`@Placa`, `@CEP`, `@UF`, `@Phone`), não regex solto.
2. **Ativar validação de método no service** (`@Validated` + `@Valid` no parâmetro). Corrige a classe
   inteira de uma vez, inclusive chamadores futuros, mas o raio de ação passa do funil: toda origem que
   chama `create`/`capture` passa a ser validada, e o projeto não usa esse mecanismo em lugar nenhum —
   seria o primeiro. Se for por aqui, conferir antes que o e-mail-placeholder
   (`lead+{uuid}@semcadastro.invalid`) passa no `@Email`, senão o caminho do lead quebra.

A decisão de produto que precede as duas: **quais campos o funil rejeita na entrada.** Rejeitar placa
é quase consenso (é o que gasta API paga). Rejeitar CEP/telefone é mais agressivo — some com o lead em
vez de deixar o vendedor corrigir depois. `@NotBlank` já garante que o contato existe; formato é outro
nível de rigor.

### Testes

Mesma forma da Lacuna 2, que já tem a infraestrutura pronta:

- `RequestValidationTest` — campo malformado reprova por campo, para cada regra adotada.
- `PublicControllerValidationTest` — **placa malformada devolve 400 e `verifyNoInteractions` no
  `publicQuotationService`**: é a prova de que a API paga não foi tocada, que é o ponto econômico.
- Caso no `e2e/06-public-funnel.spec.ts`, junto do Caso 6.

### Skill aplicável

`star-rest-controller` (padrão de DTO `record` + `@Valid`), com a ressalva já registrada na Lacuna 2:
**este repositório não usa `@WebMvcTest`** — o molde real é `standaloneSetup` + `GlobalExceptionHandler`.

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

> 🔎 **Parece já implementado** (visto de passagem em 2026-08-12, não auditado a fundo):
> `components/landing/use-landing-analytics.ts` só chama `loadAnalytics` quando
> `consent === "accepted"`, e o banner só aparece havendo pixel
> (`showBanner: hasPixel && consent === null`) — que é exatamente o "sem banner, não sobe pixel".
> Vale confirmar e **fechar o item** em vez de continuar tratando como bloqueio.
>
> ⚠️ **Mas o aceite de dado pessoal não é persistido.** O `acceptedTerms` é validado no passo 3 do
> formulário e fica no cliente — `PublicQuotationRequest` não tem esse campo, então não há prova de
> consentimento do lado do servidor. O próprio schema do front anota que ele é *juridicamente distinto*
> do banner de cookies: um não substitui o outro. Item novo, não coberto por este plano.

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
1. Lacuna 1 (P0) ✅ ──► 2. Lacuna 2 (P1) ✅ ──► 3. star-multitenant-review ✅ aprovar
                                                    │
                                                    └─► 5. Lacuna 3 (P1) ✅ + fix do e-mail vazio
                       4. LGPD + Resend (paralelo, fora do backend, antes do go-live)
```

Backend fechado. O que sobra do funil não é mais código deste repositório:

| Pendência | Onde | Bloqueia go-live? |
|---|---|---|
| ~~Alinhar `@UF` ao zod da landing~~ ✅ `cb31be9` | `star-protecao-admin` | — |
| ~~Rodar `e2e/06` e `07`~~ ✅ 2026-08-12 — **11 passaram**, incluindo os Casos 6 e 7 | aqui | — |
| LGPD / pixel | `star-protecao-admin` — **parece feito**, ver item 3 | sim |
| Domínio na Resend | ops | sim |

A Lacuna 1 veio primeiro por ser a única que degradava uma garantia de segurança já anunciada no
código. As duas são independentes — arquivos diferentes, sem conflito — e ficaram em **um commit por
lacuna**, no padrão da branch (`1690781` e `13b9737`).

A Lacuna 3 é fruto do passo 3 e **não bloqueia o merge** (é pré-existente, não regressão). Ela pede uma
decisão de produto antes de virar código, então não entra na mesma leva.

Ao fechar: rodar `./gradlew build` (Testcontainers) e `API_URL=http://localhost:8080 npx playwright
test e2e/06-public-funnel.spec.ts e2e/07-leads.spec.ts`.

### O que o passo 3 verificou (2026-08-11)

**Veredito: aprovar** — nenhuma violação de isolamento, RBAC ou escopo; nenhuma migration necessária
(o diff não toca `@Entity`/`@Column`). Confirmações que valem guardar:

- Os 100 de `complement`/`neighborhood`/`city` são **corroborados de forma independente** por
  `CreateCustomerAddressRequest:12-14`, que já usava 255/20/100/100/100 no caminho autenticado — os 255
  de `leads` teriam divergido do irmão autenticado.
- `funnelSegments` usa o mesmo primitivo que o `DispatcherServlet` (`RequestPath.parse` →
  `PathContainer` + `valueToMatch()`), então as duas visões do path não podem mais divergir.
- O `catch (IllegalArgumentException)` do filtro é defensivo e inalcançável nesta stack: verificado ao
  vivo que `looku%ZZ` leva **400 do Tomcat**, no conector, antes da cadeia de filtros.
- ⚠️ **Não uniformizar `TenantAwareCorsConfigurationSource:79` com o filtro.** Ele compara URI crua de
  propósito e falha *fechado* (encoding no prefixo → `null` → nega). No freio, `null` significava
  "deixa passar" — mesma pergunta, respostas opostas, ambas corretas.

## Achado da execução do e2e — 🟡 fora do escopo do funil

O e2e rodou em 2026-08-12 (`API_URL=http://localhost:8080`): **11 passaram**, 1 pulado (Caso 5, precisa
de `E2E_EXTERNAL_APIS=1`) e **2 falharam por um bug que não é deste plano**.

Os dois testes que falharam afirmam que uma rota inexistente devolve **404** (`GET
/api/v1/public/units/slug/matriz`, regressão do G2) e que um método não suportado devolve **405**
(`POST` de lead no painel). Os dois recebem **500**.

**Causa:** `GlobalExceptionHandler:174` tem um `@ExceptionHandler(Exception.class)` que devolve 500.
As exceções de MVC do Spring — `HttpRequestMethodNotSupportedException`, `NoResourceFoundException` —
**implementam** a interface `ErrorResponse` mas **não estendem** `ErrorResponseException`, então o
handler de `:164` não as pega e o catch-all as engole. Verificado com `javap`:
`HttpRequestMethodNotSupportedException extends ServletException implements ErrorResponse` — irmão,
não subclasse.

**Não é regressão desta branch.** O catch-all veio de `c7b3c07` (reestruturação de pacotes), muito
antes do ponto em que esta branch saiu (`028c0fd`). Reproduz fora do funil inteiro: `DELETE
/api/v1/auth/login` → 500. Os dois testes nasceram nesta branch (`d7a14b6`, `ee71a30`) já com a
expectativa **correta**, e nunca haviam rodado localmente por falta de credenciais — a suíte aponta
para produção por padrão.

**Impacto:** status errado para o cliente (404/405 viram 500) em **toda** a API, não só no funil, e
todo 404 vira erro de servidor no Sentry.

**Correção (não feita — raio de ação em todos os endpoints, decidir à parte):** ou declarar handlers
para as exceções específicas do MVC, ou fazer o `GlobalExceptionHandler` estender
`ResponseEntityExceptionHandler` — este é o caminho canônico, mas muda o corpo dessas respostas para
`ProblemDetail` e exige manter o formato `ErrorResponse.of(...)` da casa.

---

## Reservado — achados da auditoria Fable 5

Uma auditoria multi-agente independente do mesmo diff está prevista (prompt em
`scratchpad/prompt-review-fable-landing.md`), com escopo mais largo: concorrência, N+1, cobertura de
teste, cache de CEP, XSS de segunda ordem via pixel/UTM. Os achados que sobreviverem à verificação
entram **nesta seção**, com a mesma estrutura (problema → falha concreta → correção → teste), e o
cruzamento com o relatório acima é o que descarta falso-positivo dos dois lados.
