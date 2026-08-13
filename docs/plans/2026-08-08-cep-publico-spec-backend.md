# CEP público na landing — spec para o `star-protecao-api`

> **Data:** 2026-08-08 · **Status:** ✅ **IMPLEMENTADO** (2026-08-08)
> **Origem:** redesenho da landing (3 passos). O passo 3 autopreenche o endereço pelo CEP.
> **Repo alvo:** `star-protecao-api`. O front já estava pronto e chamando; o autopreenchimento passou
> a funcionar **sem tocar uma linha dele**, como previsto.

## O problema

O endpoint de CEP existe, mas **exige login**:

```java
// customer/api/CepController.java
@GetMapping("/{cep}")
@PreAuthorize("hasAnyRole('OWNER','ADMIN','MANAGER','SELLER')")
public ResponseEntity<CepResponse> lookup(@PathVariable String cep)
```

A landing é anônima (`permitAll` só em `/api/v1/public/**`), então o visitante levaria **401**.

## A rota precisa nascer dentro do prefixo `tenants/`

```
GET /api/v1/public/tenants/{tenantId}/cep/{cep}
```

**Não** `/api/v1/public/cep/{cep}`. O motivo está registrado na Fase 0:

> "O rate limit escopa `/api/v1/public/tenants/`, não `/api/v1/public/**`. Custo aceito:
> endpoint público novo fora do prefixo `tenants/` **nasce sem freio**."

Este endpoint dispara **uma chamada externa (ViaCep) por requisição**. Fora do prefixo, seria
exatamente o vetor que o `PublicRateLimitFilter` existe para conter — e a única forma de descobrir
seria pela conta da ViaCep ou por ela bloqueando o IP de saída.

O `tenantId` aqui não autoriza nada (CEP não é dado de tenant); serve só para colocar a rota sob o
filtro e manter a forma das outras três do funil.

## O que muda

| # | Onde | Mudança |
|---|---|---|
| 1 | `PublicController` | handler novo delegando ao `CepLookupService` já existente |
| 2 | `PublicRateLimitFilter` | balde próprio para `cep` — mais folgado que o `vehicle-lookup` (a ViaCep é grátis) e mais apertado que o `unit-lookup`; sugestão: **20/IP/10min**, lembrando de **dividir por 2** (duas máquinas) |
| 3 | `application.properties` | chaves `app.public-funnel.rate-limit.cep.*`, com override folgado no `-dev` |

Nada de novo no service, no DTO ou no schema: `CepLookupService` e `CepResponse` já servem.

O `CepController` autenticado **continua existindo** — o painel o usa e o contrato dele não muda.

## Contrato (já implementado no front)

```
GET /api/v1/public/tenants/{tenantId}/cep/18000000
→ 200 { cep, street, neighborhood, city, state }   // campos nuláveis
→ 400 CEP malformado (menos de 8 dígitos)
→ 404 CEP inexistente
→ 429 Retry-After
→ 502 ViaCep fora do ar (ExternalApiException já mapeada)
```

## O que ficou diferente da spec

### 1. A rota sob `tenants/` era necessária, mas NÃO era suficiente

A spec acertou o caminho pelo motivo certo, mas o freio não vinha de graça: o
`PublicRateLimitFilter.classify()` exigia `parts[1] == "units"` e pelo menos 4 segmentos. O path
`{tenantId}/cep/{cep}` tem **3** e não casava — a rota teria nascido **sem freio**, exatamente o que a
spec queria evitar. Colocar sob o prefixo é o pré-requisito; ensinar o `classify` é o que faz valer.

Travado por teste (`cepLookupIsThrottledOnItsOwnBucket`), porque a falha aqui é silenciosa: nada
quebra, só a conta da ViaCep sobe.

### 2. Sem segundo eixo — e isso é uma decisão, não uma omissão

O análogo do eixo por unidade seria um balde por tenant. Mas este endpoint **não valida o
`tenantId`** (a própria spec diz que ele não autoriza nada): bastaria variar o UUID para escapar do
balde. **Um eixo que o atacante escolhe não é um eixo**, e fingir que é seria pior que não ter — daria
falsa sensação de cobertura. `Target.perUnit` passou a ser nulável para expressar isso.

### 3. `404` exigiu mudar o service (a spec documentava um contrato que o código não cumpria)

`CepLookupService` lançava `IllegalArgumentException` tanto para CEP malformado quanto para
inexistente, e o `GlobalExceptionHandler` mapeia isso para **400** — a spec prometia 404. Separado:
inexistente virou `EntityNotFoundException` (404), malformado seguiu 400.

Isso muda também o `CepController` autenticado, que compartilha o service. Verificado: **o painel não
consome esse endpoint**, então não há consumidor a quebrar.

### 4. Cache — não estava na spec, e é o que protege o ponto que ela levantou

A spec observou que "este endpoint dispara uma chamada externa por requisição". A consequência que
faltava nomear: enquanto o autopreenchimento era do browser, quem chamava a ViaCep era o visitante, de
milhares de IPs. Agora somos **nós, de duas máquinas** — e um bloqueio do nosso IP de saída derruba o
CEP para **todos os tenants de uma vez**. Antes, um visitante abusivo queimava a cota dele.

`CepCache`: LRU limitado (10k entradas) com TTL de 24h.

- **Cacheia erro também**, e essa é a metade que mais importa: o abuso previsível é *varrer* números de
  8 dígitos, e quase nenhum existe — cachear só os acertos deixaria justamente o caminho do atacante
  batendo na ViaCep a cada requisição.
- **O teto não é otimização:** a chave é escolhida por quem chama e o espaço tem 100 milhões de
  valores; sem limite, a mesma varredura vira consumo de heap.
- TTL longo porque a base dos Correios muda em escala de meses. O que se perde é um logradouro novo
  demorar até 24h para autopreencher — irrelevante perto de derrubar a integração para todo mundo.

## Estado do front

`lookupCep()` em `star_protecao_web/lib/public-api.ts` já chama essa URL. Até o backend entregar, a
chamada falha e **o visitante preenche o endereço à mão** — que é o comportamento anterior ao
redesenho. Nada quebra; só não autopreenche.

Coberto por dois testes em `quote-form.test.tsx`:
- CEP disponível preenche rua/bairro/cidade/UF e chama `lookupCep(tenantId, cep)`;
- **CEP indisponível não trava o funil** — os campos seguem editáveis e o envio continua possível.

Quando o endpoint subir, o autopreenchimento passa a funcionar sem tocar em uma linha do front.
