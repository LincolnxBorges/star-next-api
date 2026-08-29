# Plano de execução — Timeouts nos clientes HTTP externos

> Follow-up 2 do módulo `notification` v2 (ver `2026-08-28-notification-v2-plano-execucao.md`).
> Escopo: **todo cliente HTTP que a aplicação usa para falar com terceiros passa a ter connect e read
> timeout explícitos**, e o orçamento de tempo do `NotificationRetryJob` passa a fechar contra o lease.
>
> Data: 2026-08-29. Base: `main` em `3f8cdca` (PRs #57 e #58 já mergeadas).

---

## Por que agora

O comentário em `application.properties` que acompanhou o commit `0deca0b` já diz o essencial:

> *"O `NotificationRetryJob` é o primeiro que faz I/O EXTERNO — até `batch-size` chamadas a
> Resend/Meta por ciclo (…). Uma requisição pendurada prenderia a única thread e pararia os outros
> seis junto, incluindo a recarga de domínios de CORS, de que o login de tenant whitelabel depende."*

O pool de 4 threads de scheduler **contém** o dano; não trata a causa. Uma chamada sem read timeout
continua podendo ficar pendurada indefinidamente — agora prendendo 1 de 4 threads em vez de 1 de 1.

---

## Fase 0 — verificação da premissa (FEITA nesta sessão, antes de planejar)

A memória registrava *"o SDK da Resend não expõe timeout, chamada fica pendurada para sempre"*. Isso
está **parcialmente errado**, e a correção muda a prioridade das fases. O que os bytecodes dizem:

### Resend `4.2.0` — tem 10s, mas não tem onde configurar

```
com.resend.core.service.BaseService(String apiKey):
    this.httpClient = new com.resend.core.net.impl.HttpClient();   // campo final
com.resend.core.net.impl.HttpClient():
    this.httpClient = new okhttp3.OkHttpClient();                  // default puro
okhttp3.OkHttpClient$Builder():
    connectTimeout = 10000; readTimeout = 10000; writeTimeout = 10000;   // sipush 10000
    callTimeout   = 0                                                    // sem teto de chamada
```

Ou seja: **um socket morto cai em 10s**. O que não existe é `callTimeout` — uma resposta que goteja
bytes renova o read timer para sempre. E o `Resend` não expõe ponto de injeção nenhum: `Emails` é
`final`, `BaseService.httpClient` é campo `final` inicializado no construtor, `Resend` só guarda a
apiKey. Configurar o SDK por fora exigiria reflexão em campo final — inaceitável no Java 25.

Dois achados **piores** que o timeout, no mesmo caminho:

```
com.resend.Resend.emails():  return new Emails(this.apiKey);   // ← instância NOVA por chamada
```

`Emails` estende `BaseService` → **cada e-mail enviado constrói um `OkHttpClient` novo**, com
connection pool, dispatcher e thread pool próprios. Zero reuso de conexão; TLS handshake completo a
cada envio. O próprio OkHttp documenta que a instância deve ser compartilhada pelo processo.

E `ResendException` continua sem status HTTP — daí o regex `RESEND_STATUS` no
`NotificationDispatcher`, que é dívida assumida e documentada lá.

### `WhatsAppCloudApiClient` — esse sim é ilimitado

```java
RestClient.builder().baseUrl(...).build()   // sem .requestFactory(...)
```

`DefaultRestClientBuilder.initRequestFactory()` escolhe, nesta ordem: HttpComponents → Jetty →
Reactor → JDK → Simple. **HttpComponents vence**, porque `httpclient5:5.5.2` está no runtime
classpath — trazido por `anthropic-java-core:2.40.1` ← `spring-ai-anthropic:2.0.0`. O construtor
no-arg de `HttpComponentsClientHttpRequestFactory` não define `responseTimeout`: **a espera pela
resposta é ilimitada**.

⚠️ Note a fragilidade: qual fábrica HTTP a aplicação usa — e portanto quais defaults valem — é hoje
**efeito colateral de uma dependência transitiva do módulo de IA**. Se o Spring AI trocar de cliente
HTTP numa atualização, a fábrica muda sozinha e os defaults junto.

### O mesmo buraco em mais dois clientes

`PowerCrmClient` e `WdApiFipeClient` também usam `RestClient.builder()` sem fábrica — e rodam na
**thread de request do funil público de cotação**, não num job. Um hang ali segura uma thread do
Tomcat e trava a landing. `CepLookupService` já faz certo (`SimpleClientHttpRequestFactory` com
3s/5s explícitos) e serve de precedente na casa.

### O conflito que ninguém tinha visto: timeout × lease

`NotificationRetryJob.retryPending()` chama `dispatcher.dispatch()` **em série, na thread do
scheduler**, para `batch-size = 50`, sob `lease-duration = 10min`. Hoje isso não tem teto de tempo —
o que, ironicamente, é o que o esconde. **No momento em que cada chamada ganha um teto, o lote ganha
um pior caso:**

```
50 linhas × (connect 5s + read 10s) = 750s  >  600s de lease
```

Lease expirado com o job ainda trabalhando = a outra máquina do Fly (o `fly.toml` mantém 2)
reivindica as mesmas linhas e **manda a notificação duas vezes**. Adicionar timeout sem mexer nesse
orçamento troca um bug por outro.

---

## Decisões travadas com o usuário (2026-08-29)

1. **Sair do SDK da Resend** no caminho de envio, trocando por `RestClient`. Não é só pelo timeout:
   é o que devolve o **status HTTP de verdade** e mata o regex de classificação de erro.
2. **`PowerCrmClient` e `WdApiFipeClient` entram no mesmo trabalho** — mesma correção, impacto maior
   (thread de request do funil público).

Descartada explicitamente: envolver `resend.emails().send` num `CompletableFuture.orTimeout`. O
timeout do future não cancela a thread bloqueada no socket — ela continua presa, e ainda ganhamos uma
thread órfã por chamada.

---

## Estratégia: um piso global + herança, não N lugares para esquecer

Duas camadas, e a segunda é o que realmente fecha o buraco:

**(a) Piso global em `application.properties`.** O Boot 4 tem `spring.http.clients.*`, que o
`RestClientBuilderConfigurer` aplica ao **bean** `RestClient.Builder` (e ao
`ClientHttpRequestFactoryBuilder`).

**(b) Os clientes passam a injetar o bean `RestClient.Builder`** em vez de chamar o estático
`RestClient.builder()`. É a linha que faz (a) valer: **`spring.http.clients.*` não alcança o método
estático**, e é exatamente por isso que os quatro clientes de hoje estão sem timeout apesar de o
projeto ser Boot 4. O bean é prototype-scoped — cada injeção recebe um builder novo, mutável com
segurança.

Onde um orçamento diferente se justificar, o cliente sobrescreve com `.requestFactory(...)`; o
default herdado deixa de ser "infinito" para ser "o piso".

**Valores do piso: `connect-timeout=5s`, `read-timeout=10s`.** Justificativa: a Graph API da Meta e a
API da Resend respondem em centenas de milissegundos; 10s já é uma cauda muito generosa. Igualar o
read do OkHttp (10s) também mantém o comportamento do e-mail **inalterado** na prática — a Fase 4
troca o cliente, não o orçamento, o que reduz o risco da migração.

---

## Fase 1 — piso global e fábrica pinada

### Modificar `src/main/resources/application.properties`

```properties
# --- Clientes HTTP de saída ---
# Piso de timeout para TODO RestClient construído a partir do bean RestClient.Builder.
# ⚠️ NÃO alcança RestClient.builder() (estático) — por isso os clientes deste projeto injetam o bean.
# Sem isto a fábrica default espera a resposta para sempre, e uma chamada pendurada prende a thread
# do scheduler (NotificationRetryJob) ou a thread de request do Tomcat (funil público de cotação).
spring.http.clients.connect-timeout=5s
spring.http.clients.read-timeout=10s

# Pinar a fábrica em vez de deixar o Spring detectar. A detecção escolhe HttpComponents porque
# httpclient5 está no classpath por transitividade de anthropic-java-core (Spring AI). Uma
# atualização do módulo de IA trocaria a fábrica — e os defaults — sem ninguém perceber.
spring.http.clients.imperative.factory=http-components
```

### Modificar `build.gradle.kts`

```kotlin
// Declarado DIRETO, não herdado do Spring AI: a fábrica HTTP da aplicação está pinada em
// http-components (application.properties), então esta dependência é escolha nossa.
implementation("org.apache.httpcomponents.client5:httpclient5")
```

(sem versão — vem do BOM do Boot.)

### Verificar
- `./gradlew build`
- A aplicação sobe e `/actuator/health` responde (a fábrica pinada precisa existir de fato).

---

## Fase 2 — `WhatsAppCloudApiClient` herda o piso

### Modificar `whatsapp/infrastructure/WhatsAppCloudApiClient.java`

```java
public WhatsAppCloudApiClient(WhatsAppFlowsConfig config, RestClient.Builder restClientBuilder) {
    this.restClient = restClientBuilder      // ← bean: traz connect/read timeout de spring.http.clients
            .baseUrl(...)
            .build();
    ...
}
```

Nada mais muda: `sendTemplateMessage` já propaga a exceção, e `NotificationDispatcher.isRetryable`
já classifica `ResourceAccessException`/`SocketTimeoutException` como retentável — que é
exatamente o que o timeout do HttpComponents lança. **Um envio que estourar o timeout vira `PENDENTE`
com backoff, não `FALHOU`.**

### Verificar
- Teste novo `WhatsAppCloudApiClientTimeoutTest`: `MockRestServiceServer` não serve (ele não dorme).
  Usar um `HttpServer` (`com.sun.net.httpserver`, JDK) que aceita a conexão e **nunca responde**;
  asserta que `sendTemplateMessage` lança dentro de ~10s em vez de pendurar, e que
  `NotificationDispatcher.isRetryable` devolve `true` para a exceção lançada.

---

## Fase 3 — fechar o orçamento de tempo do retry job

Sem isto, a Fase 2 introduz o risco de envio duplicado descrito na Fase 0.

### Modificar `notification/infrastructure/NotificationConfig.java`

```java
// batchSize 50 → 25.
// A conta que manda: com timeout, o lote ganhou um pior caso, e ele precisa caber no lease.
//   25 × (connect 5s + read 10s) = 375s   contra   lease de 600s   → 62% de ocupação.
// Com os 50 antigos daria 750s > 600s: o lease expiraria com o job ainda trabalhando, e a outra
// máquina do Fly (fly.toml mantém 2) reivindicaria as MESMAS linhas — notificação enviada duas vezes.
private int batchSize = 25;
```

Alternativa considerada e descartada: manter 50 e subir o lease para 20min. Custa mais no caso que
importa — se a máquina morre no meio do lote, as linhas ficam invisíveis pelo dobro do tempo.

### Criar `notification/NotificationRetryBudgetTest.java`

Teste de **invariante**, no espírito do `NotificationListenerWiringTest`: lê
`application.properties` e os defaults de `NotificationConfig.Retry` e asserta

```
batchSize × (connectTimeout + readTimeout)  <  leaseDuration × 0,7
```

falhando com a mensagem que explica *por que* (risco de duplo envio). É o que impede alguém, daqui a
seis meses, de subir `batch-size` de volta para 50 ou o read timeout para 30s sem refazer a conta.

### Modificar o comentário do scheduler em `application.properties`
A justificativa atual ("o SDK da Resend não expõe timeout de leitura") deixa de valer — atualizar
para refletir que agora existe teto, e que o pool continua sendo o que impede um job lento de atrasar
os outros seis.

---

## Fase 4 — Resend: sair do SDK

### Criar `notification/infrastructure/ResendEmailClient.java`

Um POST em `https://api.resend.com/emails`, `Authorization: Bearer {apiKey}`:

```java
record SendEmailRequest(String from, List<String> to, String subject, String html,
                        Map<String, String> headers) {}
record SendEmailResponse(String id) {}

public String send(...) { ... restClient.post().uri("/emails")... }
```

Construído a partir do bean `RestClient.Builder` (herda o piso) — **e com uma instância só para o
processo**, o que já corrige o `new OkHttpClient()` por e-mail do SDK.

**Idempotência (verificar na doc da Resend antes de implementar).** Se `Idempotency-Key` for
suportado em `POST /emails`, mandar o **id da notificação** como chave: as até 4 tentativas de uma
linha compartilham o mesmo id, então um timeout que na verdade entregou não vira e-mail duplicado
para o associado. Se não for suportado, seguir sem — e registrar em "riscos".

### Modificar `notification/infrastructure/ResendConfig.java`
O bean condicional (`@ConditionalOnExpression("!'${app.resend.api-key:}'.isBlank()")`) passa a
produzir o `ResendEmailClient` em vez do `Resend`. A propriedade e o gate ficam iguais.

Acrescentar `app.resend.base-url` (default `https://api.resend.com`). O SDK tinha a URL cravada em
constante; ter a base configurável é o que permite o smoke do caminho ruim (verificação 4) apontar
para um endpoint que não responde, sem recompilar.

### Modificar `notification/application/service/EmailService.java`
Troca `Resend` por `ResendEmailClient`; `throws ResendException` sai da assinatura de `send`. Todo o
resto (Thymeleaf, `resolveFrom`, `unsubscribeHeaders`, o javadoc sobre propagar a exceção) fica.

### Modificar `notification/application/service/NotificationDispatcher.java` — **simplificação**
Este é o ganho colateral que justifica a fase:

- **Apagar** `RESEND_STATUS`, `resendStatus(String)` e o ramo `instanceof ResendException` do
  `isRetryable`, com todo o javadoc que explicava o parsing.
- A classificação passa a cair nos ramos que **já existem**: `HttpClientErrorException.TooManyRequests`
  → retentável, `HttpClientErrorException` → permanente, `HttpServerErrorException` /
  `ResourceAccessException` → retentável. O 403 de domínio não verificado continua sendo permanente,
  agora por status real em vez de regex.
- `describe(e)` continua informativo: a mensagem de `HttpClientErrorException` inclui status **e** o
  corpo da resposta, então o `failure_reason` no histórico segue trazendo o texto de erro da Resend.
  Travar isso com asserção no teste.

### Modificar `build.gradle.kts`
Remover `implementation("com.resend:resend-java:4.2.0")`.

> **Verificado na execução: `okhttp`/`okio` NÃO saem do classpath.** A expectativa de imagem menor
> não se confirmou — `spring-ai-anthropic:2.0.0` depende de okhttp diretamente, além do httpclient5
> que vem por `anthropic-java-core`. O processo continua com duas stacks HTTP; a diferença é que
> nenhum código nosso passa mais pela do OkHttp.

### Modificar os testes
- `EmailServiceTest`: `@Mock Resend` → `@Mock ResendEmailClient`. Os casos de injeção de header no
  `From` (o do `Bcc:` no nome do tenant) não mudam.
- `NotificationDispatcherTest`: os casos de `ResendException` viram `HttpClientErrorException` /
  `HttpServerErrorException` com os mesmos status (403, 503, 429, 422, 401) e as mesmas expectativas.
  Os testes de `resendStatus` são apagados junto com o método.
- Novo `ResendEmailClientTest` com `MockRestServiceServer`: serialização do corpo (incluindo os
  headers `List-Unsubscribe`), leitura do `id` da resposta, e 4xx/5xx produzindo as exceções que o
  dispatcher espera.

---

## Fase 5 — clientes do funil público

### Modificar `vehicle/infrastructure/PowerCrmClient.java` e `WdApiFipeClient.java`
Mesma mudança da Fase 2: injetar `RestClient.Builder` em vez do estático. Aqui o argumento é mais
forte que no job — a chamada acontece na thread de request do `PublicController`, e um hang segura
uma thread do Tomcat com o associado olhando para o spinner.

`CepLookupService` fica **como está**: já tem 3s/5s explícitos, mais apertados que o piso, e a
`SimpleClientHttpRequestFactory` dele é escolha deliberada (não precisa de connection pool para um
lookup cacheado).

---

## Fase 6 — documentação

- **`CLAUDE.md` (backend)** — uma linha na seção de padrões: todo cliente HTTP externo injeta o bean
  `RestClient.Builder`; `RestClient.builder()` estático não herda os timeouts e não deve ser usado.
- **`docs/plans/2026-08-28-notification-v2-plano-execucao.md`** — marcar o follow-up 2 como feito e
  apontar para este doc.
- **Memória `notification-v2-plan`** — follow-up 2 concluído; próximo = follow-up 3 (cadastro de
  templates HSM por tenant).

---

## Riscos e trade-offs

- **Timeout não significa não-entrega.** Uma chamada que estoura o read timeout pode ter sido
  processada pelo provedor. O retry então reenvia. Para e-mail isso é mitigável com
  `Idempotency-Key` (Fase 4); **para o WhatsApp não é** — a Cloud API não oferece chave de
  idempotência para envio de mensagem. O módulo passa a ser explicitamente **at-least-once** nesse
  canal. É o trade-off certo: perder o aviso de um sinistro é pior que duplicá-lo.
- **O texto de `failure_reason` muda de formato** para e-mail (mensagem do RestClient em vez da do
  SDK). Linhas antigas no histórico continuam com o texto velho. Cosmético.
- **Pinar `http-components`** troca uma escolha implícita por uma explícita, mas cria uma dependência
  direta a mais. Mitigado declarando `httpclient5` no `build.gradle.kts` — a escolha passa a ser
  nossa e deixa de depender do que o Spring AI arrasta.
- **`batch-size` 25 dobra o número de ciclos** para drenar uma fila grande (a cada 5 min). Com 2
  máquinas e o `SKIP LOCKED`, o throughput efetivo é 50/ciclo. Suficiente para o volume atual.

---

## Fora de escopo, e por quê

- **R1 (saturação do pool perde notificação).** Segue como está — mudança que precisa entrar sozinha,
  com gatilho próprio (`Notification task rejected` no Sentry). Desenho na Fase 11 do plano da v2.
- **Timeouts do cliente do Spring AI / Anthropic.** Tem configuração própria e outro perfil de
  latência (uma resposta de LLM legitimamente demora mais que 10s). Um piso de 10s ali quebraria o
  chat.
- **AWS SDK v2 / S3.** Traz os próprios defaults de `apiCallTimeout` e `attemptTimeout`; não é um
  `RestClient`.
- **`WhatsAppClient` legado** (intermediário estilo Evolution API). Nunca enviou nada em nenhum
  ambiente e está marcado para remoção.

---

## Ordem de execução

Fases 1 → 2 → 3 em um commit cada; **a 3 não pode ficar para depois da 2** (é ela que fecha o
orçamento que a 2 abre). Fase 4 em commit próprio, por ser a de maior superfície. Fases 5 e 6
fecham.

## Verificação end-to-end

1. `./gradlew build` — 494 testes verdes + os novos.
2. `star-multitenant-review` no diff (esperado: nenhum achado — nada aqui toca rota, escopo ou
   schema; **não há migration nesta PR**).
3. Smoke local: subir com `EMAIL_PREVIEW_DIR` e disparar um envio real pela Resend (a chave de dev já
   está no `.env`), confirmando que o e-mail chega **e** que o `provider_message_id` foi gravado — é o
   que prova que a leitura do `id` da resposta nova está correta.
4. Smoke do caminho ruim: apontar `app.resend.base-url` para um endpoint que não responde e confirmar
   que a linha vira `PENDENTE` com `failure_reason` de timeout em ~10s, e não fica presa.


---

## Registro de execução (2026-08-29)

Branch `feat/timeouts-clientes-http`, a partir de `3f8cdca`. Build verde, **504 testes** (eram 494).

### O que ficou diferente do planejado

- **A Fase 5 foi encontrada pela Fase 2, não pela leitura.** A regra ArchUnit escrita para proteger o
  `WhatsAppCloudApiClient` apontou sozinha o `PowerCrmClient` e o `WdApiFipeClient`. Isso mudou o
  desenho da verificação: em vez de um teste de timeout por cliente — que não protegeria o **quinto**
  —, entrou uma regra estrutural (`HttpClientTimeoutArchitectureTest`) que proíbe
  `RestClient.builder()` estático em todo o código de produção, com o `CepLookupService` como exceção
  nomeada (ele define 3s/5s próprios).
- **O teste de socket lento não foi escrito.** A cobertura ficou em três camadas mais baratas e menos
  frágeis: a regra estrutural (o cliente usa o bean), o `NotificationRetryBudgetTest` (as propriedades
  existem e a conta fecha) e o `readTimeoutIsRetryable` no dispatcher (o timeout vira backoff, não
  falha terminal). Um teste que dorme 10s pagaria em flakiness pelo que essas três já provam.
- **`Idempotency-Key` confirmado na doc da Resend** — único por requisição, 256 caracteres, expira em
  24h. O id da notificação (UUID, 36 chars) cabe, e o backoff máximo do módulo (5→15→45min) fica bem
  dentro da janela. Implementado.
- **Lacuna de wiring fechada com um teste a mais.** O `StarProtecaoApiApplicationTests` não prova o
  bean da Resend: o profile `test` não define `app.resend.api-key`, então a condição desliga o bean.
  Entrou o `ResendConfigTest` (`ApplicationContextRunner`) para provar que ele é montado a partir do
  bean `RestClient.Builder` — e que continua sumindo sem chave.

### Dois erros que os testes pegaram (e que valem lembrar)

- **`HttpClientErrorException.create` devolve `HttpClientErrorException` mesmo para um status 5xx** —
  não olha a faixa. Um helper de teste construído por ali afirmava que 503 era permanente, o oposto
  da regra. A escolha do tipo tem que ser por faixa.
- **O overload de `create` sem mensagem produz um `"403 Forbidden"` seco**, sem o corpo. O caminho
  real passa pelo `DefaultResponseErrorHandler`, que monta `403 Forbidden: "{corpo}"` — é o que
  mantém o motivo do provedor ("domain is not verified") visível no `failure_reason`. O
  `ResendEmailClientTest` prova isso indo pelo error handler de verdade, com `MockRestServiceServer`.
