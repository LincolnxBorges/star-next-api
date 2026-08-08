# Landing de cotação pública por tenant — Design

> **Data:** 2026-08-04 · **Revisado:** 2026-08-06 · **Status:** desenhado e decidido, nada codado
>
> 📋 **Cópia sincronizada.** O original vive em
> `star-protecao-admin/docs/plans/2026-08-04-landing-cotacao-publica-design.md`. O módulo cruza os
> dois repositórios; a cópia existe para que uma sessão aberta no backend seja autossuficiente.
> **Editou aqui? Replique lá** — cópias divergentes são piores que cópia nenhuma.
>
> **Estado atual (as-is):** `star-protecao-admin/docs/funil-cotacao-publica.md` (outro repo)
>
> Na revisão de 06/08 fecharam-se as 5 decisões pendentes e o escopo que faltava (dev local, teste de
> isolamento, critério de aceite). **Não há mais bloqueador de definição** — ver *Decisões travadas*.

Página pública de cotação, **uma por unidade**, servida no **domínio próprio de cada cliente**.
Substitui o app Fly `star-protecao-landing` (legado, fora da produção).

## Premissa que orienta todo o desenho

**50 clientes não são 50 landing pages.** São uma página, um deploy, e resolução de tenant e unidade
em runtime — exatamente como o painel já faz. A quantidade de código por cliente novo é **zero**.

Corolário operacional: **customização de cliente mora no banco, nunca no repositório.** Pasta por
cliente, build por cliente, config commitada por cliente ou branch por cliente quebram no cliente 5,
não no 50.

## Decisões travadas

| Tema | Decisão | Por quê |
|---|---|---|
| **URL** | `app.{domínioDoCliente}/cotar/{unitSlug}` | Reusa a convenção `app.{customDomain}` que o painel e o CORS dinâmico já implementam |
| **Tenant** | Resolvido pelo **host** | `custom_domain` é `UNIQUE` no banco e o lookup já filtra `isActive` — o discriminador de tenant fica fora do alcance do cliente |
| **Unidade** | Slug no **path**, resolvido **dentro** do tenant | Completa o par `(tenant, unitSlug)`, que é o índice único real (`V30`) |
| **Domínio próprio** | Obrigatório | Só há um formato de link; sem `custom_domain` cadastrado, não há landing |
| **Ordem dos segmentos** | `/cotar/{unitSlug}`, não `/{unitSlug}/cotar` | Segmento estático primeiro elimina a colisão com o `$unitSlug` do painel |
| **SEO** | Fora de escopo | Destino de link pago/orgânico social; SPA client-side basta |
| **Branding** | Paleta derivada de `primaryColor` em runtime | Um campo preenchido vira página inteira, sem designer por cliente |
| **Conteúdo** | Derivado do cadastro do tenant e da unidade — **zero campo de conteúdo** | O onboarding já coleta o suficiente; campo novo é decisão de design tomada 50 vezes |

### Decisões da revisão de 06/08

| # | Tema | Decisão | Consequência |
|---|---|---|---|
| 1 | **Estado do rate limit** | **Em memória, aceitando o 2×** | Não há Redis nem cache no projeto e `fly.toml:42` roda `min_machines_running = 2`. Cada máquina tem seu balde → limite efetivo dobrado. Calibrar o número **dividido por 2** e documentar |
| 2 | **Onde a landing mora** | **Mesmo app (`star-next-admin`)** | Forçado: mesmo host + path, e o Fly não roteia path entre apps. Deploy da landing = deploy do painel |
| 3 | **Unidade sem preço** | **Captura o lead + "um vendedor entrará em contato"** | Não bloqueia a página. Exige honrar `saveAsLead` e uma entidade `Lead` — ver seção própria |
| 4 | **Contrato do formulário** | **Perguntar `clientCategory` e `usageType`, com default marcado** | Evita mis-pricing quando o PowerCRM não classifica o veículo |
| 5 | **Pixel de anúncio** | **Cada cliente com o seu** | Campos por tenant (`metaPixelId`, `gaMeasurementId`) + **consentimento LGPD deixa de ser opcional** |

### Por que `/cotar/{unitSlug}` e não `/{unitSlug}/cotar`

O painel já usa o primeiro segmento como slug de unidade: `_unitLayout.tsx` tem `path: "$unitSlug"`,
dentro de `_authenticated`. Uma rota pública `/{unitSlug}/cotar` *funcionaria* — não existe filho
`cotar` sob o `unitLayout` — mas criaria uma palavra reservada implícita: qualquer pessoa que
adicionasse uma tela `cotar` no painel quebraria a landing em silêncio. O segmento estático primeiro
remove a classe inteira de risco por uma palavra de ordem no link.

### Por que o tenant vem do host e não do path

Um `tenantSlug` no path seria informado pelo cliente e teria que ser validado. O host não: ele é
verificado pelo DNS e pelo certificado TLS antes de a requisição chegar, casa com um campo `UNIQUE`
e já passa por `.filter(Tenant::isActive)` (`TenantService:88,96`). É o discriminador mais barato e
mais difícil de forjar que existe nesta aplicação.

---

## Gates de isolamento — bloqueiam o go-live

Estes três não são melhorias. Sem eles existe risco concreto de dado cruzar entre clientes, e a
primeira landing não sobe.

### G1 — Escopar os três endpoints públicos por tenant

Hoje os passos 2 e 3 recebem `unitId` cru no path e resolvem com `findByIdAndActive(unitId, true)`
(`PublicQuotationService:96`) — **sem verificar a que tenant a unidade pertence**. Como o passo 1
devolve `id` e `tenantId` a partir de um slug adivinhável (`matriz`, `centro`, `sede`), a cadeia é
trivial: chuta o slug → obtém o UUID → **cria cotação na unidade de qualquer cliente**. Não é
vazamento de leitura, é injeção: lead falso consumindo round-robin e sujando métrica de vendedor.

Forma nova:

```
GET  /api/v1/public/tenants/{tenantId}/units/slug/{unitSlug}
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/vehicles/lookup
POST /api/v1/public/tenants/{tenantId}/units/{unitId}/quotations
```

O `tenantId` vem do lookup por host (`/api/v1/tenants/domain/{domain}`, já público, já filtra ativo),
nunca de input do usuário. Todo handler valida o vínculo unit↔tenant antes de qualquer lógica.

`UnitRepository.findBySlugAndTenantId` **já existe** — o passo 1 é trocar o finder.

### G2 — Deletar `findBySlugAndActive` do `UnitRepository`

Não basta parar de usar. Enquanto o método existir, ele volta a ser chamado — é o finder que produz
o cruzamento de tenant descrito no as-is (risco #1). Remover é o que torna o erro impossível de
repetir, não improvável.

Junto: adicionar handler para `IncorrectResultSizeDataAccessException` no `GlobalExceptionHandler`,
porque a ausência dele transformou um bug de escopo em 500 silencioso.

### G3 — Rate limit em `/api/v1/public/**`

Endpoint anônimo que dispara **duas APIs pagas por chamada** (PowerCRM + WDAPI FIPE,
`VehicleLookupService:47,63`), hoje sem nenhum freio — não há `bucket4j`, throttle ou captcha em
lugar nenhum do projeto. Duas exposições: custo direto (drenar crédito de API) e consulta veicular
gratuita e ilimitada (marca/modelo/ano/cor/FIPE de qualquer placa do Brasil).

Com landing por unidade a superfície multiplica pelo número de filiais × clientes.

**Escopar a `/api/v1/public/**`.** Aplicado globalmente, atinge o painel.

**Estado: em memória, por instância** (decisão 1). Não existe Redis nem abstração de cache no projeto,
e produção roda com `min_machines_running = 2` (`fly.toml:42`). Consequência aceita conscientemente:
**o limite efetivo é o dobro do configurado** e a contagem é inconsistente entre máquinas — o
balanceador decide qual balde você acerta.

Isso é adequado para o volume atual e não adiciona infra. As alternativas foram descartadas: contador
no Postgres é uma escrita por requisição num endpoint público (vira o próprio vetor de carga); Redis
é infra e custo novos; rate limit na borda não conhece tenant nem unidade, perdendo o segundo eixo.

> **Regra prática:** configure o número **dividido por 2**, e deixe isso escrito na chave de
> configuração. Quem for calibrar depois não vai lembrar do fator.

**Desenho** — limites por IP, diferenciados por custo do endpoint, não um teto único:

| Endpoint | Custo real | Ordem de grandeza sugerida |
|---|---|---|
| `GET …/units/slug/{slug}` | 1 query | folgado — é o page load |
| `POST …/vehicles/lookup` | **2 APIs pagas** | restritivo — é o que sangra |
| `POST …/quotations` | 1 lookup + escrita | intermediário |

Notas de implementação:

- O limite do lookup é o que importa. Um humano cotando testa 1–3 placas; qualquer coisa muito acima
  disso num intervalo curto é automação.
- **Segundo eixo, por unidade**, além do por IP: IP distribuído contorna limite por IP, mas o alvo
  (a unidade) não muda. É o que detecta raspagem da tabela de preços de um cliente específico.
- Responder **429** com `Retry-After`, tratado como mensagem amigável na landing — nunca erro cru.
- Chave de configuração por ambiente, para afrouxar em dev sem recompilar.
- **Ponto de extensão para captcha por tenant** no mesmo filtro, para ativar sob abuso direcionado
  sem redeploy (ver *Itens em aberto*).

> **Calibração:** o *preço* aparecer para um visitante anônimo **não** é vazamento — a landing mostra
> o preço a qualquer um por definição. O problema é a extração automatizada em massa da tabela de
> todas as unidades de todos os clientes. A mitigação disso é rate limit, não escopo.

---

## Backend

### Mudanças

| O quê | Onde | Nota |
|---|---|---|
| Endpoints escopados por tenant | `PublicController` | G1 |
| Validação unit↔tenant | `PublicQuotationService` | G1 |
| Remover finder ambíguo | `UnitRepository` | G2 |
| Handler de `IncorrectResultSize…` | `GlobalExceptionHandler` | G2 |
| Rate limit | filtro em `/api/v1/public/**` | G3 |
| Checar `tenant.active` | `PublicQuotationService.resolveActiveUnit` | Sai de graça se o tenant vier do lookup por host |
| **Entidade `Lead` + honrar `saveAsLead`** | `quotation/` + **migration** | **Fase 1** (decisão 3) |
| `LandingResponse` (DTO público curado) | `shared/application/dto` | Fase 1 |
| `metaPixelId` / `gaMeasurementId` no `Tenant` | entidade + migration | Fase 1 (decisão 5) |
| `source` + UTM na `Quotation` e no `Lead` | entidade + migration | Fase 2 |
| `QuotationCreatedEvent` + listener `@Async` | `quotation/domain/event` | Fase 2 |
| `phone` / `email` na `Unit` | entidade + migration | Fase 2 |
| Placeholder `.invalid` | `PublicQuotationService:74-76` | Fase 2 |

> **Migrations:** a próxima livre é a **V48**. Como Fase 1 e Fase 2 trazem várias, numerar na ordem em
> que forem mergeadas — não reservar números antecipadamente.

### Lead sem cotação (decisão 3)

Quando o lookup falha com `saveAsLead = true`, a página **não** bloqueia: mostra *"um vendedor entrará
em contato"* e captura o lead. Isso cobre `FIPE_NOT_FOUND` (inclusive "nenhuma regra de preço
encontrada"), `OVER_LIMIT`, `NOT_FOUND` e `API_ERROR`. Só `BLACKLISTED` não captura — é o único com
`saveAsLead = false`, e por bom motivo.

De quebra, isso recupera o `OVER_LIMIT`: carro acima do limite FIPE é lead qualificado, e hoje é
descartado.

**Por que uma entidade nova e não uma `Quotation`.** Na entidade `Quotation`, `monthlyFee`, `adesao`,
`adesaoComDesconto` e `fipeValue` são todos `nullable = false`. **Um lead sem preço não cabe numa
cotação.** As três saídas avaliadas:

| Opção | Veredito |
|---|---|
| **Entidade `Lead` separada** | ✅ **Escolhida.** Não polui cotação, dashboard nem financeiro |
| `Quotation` com pricing nulável + status `SEM_PRECO` | Migration mais barata, mas mexe numa entidade que contrato, financeiro e dashboard consomem |
| Gravar zeros | ❌ Envenena dashboard e financeiro |

O `Lead` guarda: contato (nome, telefone, e-mail, endereço), placa, o motivo da falha
(`VehicleLookupError`), os dados do veículo **quando houver** (`OVER_LIMIT` e `FIPE_NOT_FOUND` vêm com
`vehicle` preenchido; `NOT_FOUND` e `API_ERROR` não vêm), unidade, vendedor do round-robin, a origem e
o **status de atendimento**.

#### Status do `Lead`

Um lead que o vendedor não pode marcar como trabalhado é uma lista que só cresce. Máquina de estados
no padrão das demais entidades do domínio:

```
NOVO ──► EM_CONTATO ──► CONVERTIDO   (terminal)
  │           │
  └───────────┴────────► DESCARTADO  (terminal, exige motivo)

NOVO ──────────────────► CONVERTIDO  (atalho permitido)
```

| De | Para |
|---|---|
| `NOVO` | `EM_CONTATO`, `CONVERTIDO`, `DESCARTADO` |
| `EM_CONTATO` | `CONVERTIDO`, `DESCARTADO` |
| `CONVERTIDO` / `DESCARTADO` | — (terminais) |

- **`NOVO → CONVERTIDO` direto é permitido** — vendedor que fecha no primeiro contato não deveria pagar
  um clique intermediário. O custo é perder a taxa de contato derivada do status, recuperável pelo
  histórico de auditoria se um dia importar.
- **`DESCARTADO` exige motivo**, espelhando `rejectionReason` da `Quotation`.
- **`CONVERTIDO` é marcador manual** — não cria `Quotation` nem vincula a uma. Ligar `Lead → Quotation`
  (FK nulável + fluxo "criar cotação a partir do lead") daria conversão medida de verdade, mas é
  feature própria; fica para depois de o funil estar no ar.

A transição publica `LeadStatusChangedEvent`, no padrão do projeto — o que abre caminho para auditoria
(`AuditEntityType` novo + listener `sync`) sem acoplar nada ao service.

**Consequência no fluxo do formulário:** o lookup falha no **passo 2**, quando o visitante ainda não
informou nome nem telefone. O formulário precisa **avançar para o passo 3 mesmo com o lookup falhado**
— caso contrário não existe lead para capturar e a promessa de contato é falsa.

```
passo 2 (placa) ──✅ sucesso──→ passo 3 ──→ Quotation PENDING (com preço)
                └─❌ saveAsLead → passo 3 ──→ Lead            (sem preço)
                └─❌ BLACKLISTED ─────────→ encerra, sem captura
```

#### Alerta obrigatório: unidade sem nenhuma regra de preço

Uma unidade recém-criada, sem regra de preço cadastrada, cai nesse caminho em **100%** das visitas
(`VehicleLookupService:112-116`). A landing parece funcionar, o cliente paga, e nunca sai uma cotação
— falha silenciosa para a plataforma, visível para o cliente.

Não bloqueia a página (decisão 3), mas **o painel tem que sinalizar**: *"esta unidade não tem regra de
preço; todos os leads estão saindo sem cotação"*. É o mesmo raciocínio de observabilidade do `source`.

### Pixel de anúncio e consentimento (decisão 5)

Cada cliente roda o próprio anúncio, então cada um precisa do próprio pixel na própria landing:
`metaPixelId` e `gaMeasurementId` no `Tenant`. É **config, não conteúdo** — não contradiz o princípio
de "zero campo de conteúdo".

**O que isso arrasta:** pixel de terceiro grava cookie. O consentimento LGPD deixa de ser item em
aberto e vira **requisito de lançamento** — banner que bloqueia o disparo do pixel até o aceite. As
duas coisas não se separam: sem banner, não sobe pixel.

O consentimento do **formulário** (dado pessoal) e o de **cookies** (pixel) são jurídicamente
distintos; o banner cobre o segundo, e o primeiro é um aceite explícito no passo 3.

### `source` e UTM

Origem não é analytics de marketing — é **observabilidade**. Com 50 landings no ar, uma que para de
converter é invisível sem isso: um funil que zera é o alerta de que o certificado de alguém expirou.

Guardar origem (enum: `LANDING_PUBLICA` / `WHATSAPP_FLOW` / `MANUAL`) **e** os parâmetros de campanha,
já que o destino é tráfego pago. Migration própria; a próxima é **V48**.

---

## Frontend

### Estrutura

Uma rota, fora do `_authenticated`:

```
src/routes/publico/cotar.$unitSlug.tsx      ← a landing (única)
src/star_protecao_web/components/landing/   ← seções do template
src/star_protecao_web/lib/brand-theme.ts    ← paleta derivada de primaryColor
```

Registro manual no `router.tsx`, como filho **direto** do `rootRoute` — nunca sob `_authenticated`,
senão o guard redireciona o visitante anônimo para o login.

```
rootRoute
├── indexRoute
├── loginRoute
├── cotarRoute            ← NOVA, pública
└── authenticatedRoute
    ├── _tenantLayout
    └── _unitLayout ($unitSlug)
```

Nenhum arquivo por tenant. Nenhum build por tenant. Um deploy serve todos:

```
Um deploy  →  app.clienteA.com.br/cotar/matriz     ─┐
           →  app.clienteA.com.br/cotar/sorocaba    │  mesma rota
           →  app.clienteB.com.br/cotar/centro      │  mesmo bundle
           →  app.clienteC.com.br/cotar/zona-sul   ─┘  dados diferentes
```

### Code-splitting — não é opcional

`router.tsx` importa as **20 rotas estaticamente** hoje; não há lazy loading em lugar nenhum. Sem
split, um visitante anônimo baixa o painel inteiro (TanStack Router + Query + chat de IA + todas as
telas) para preencher um formulário de 3 passos. Em tráfego pago isso aparece como queda de
conversão, e o diagnóstico é caro. **A árvore autenticada tem que virar lazy no mesmo PR da landing.**

### Deploy acoplado ao painel (decisão 2)

A landing é servida pelo **`star-next-admin`**. Não é preferência: o host é o mesmo do painel e o Fly
não roteia por path entre apps. **Subir a landing é subir o painel** — mesma cadência de release, e um
build quebrado derruba os dois.

O raio de dano é limitado (SPA estática servida por gostatic, sem runtime compartilhado); o que se
compartilha é o build e o release. Dois amortecedores:

- **Build quebrado não sobe** — já garantido pelo `tsc -b` no `bun run build`. Só precisa estar
  consciente de que agora bloqueia dois produtos.
- **Zero import da árvore autenticada.** A landing não importa `_authenticated`, `accounts.ts` nem
  nenhum hook com JWT. O code-splitting garante isso fisicamente, e vale uma regra de ESLint
  (`no-restricted-imports` no diretório da landing) para que um refactor no painel não a quebre.

### Branding derivado

`Tenant` tem exatamente dois campos de marca: `logoUrl` e `primaryColor` (`length = 7`, um hex). Para
o painel basta; para uma landing de conversão, uma cor chapada rende página pobre — e a reação
natural (abrir mais campos) é justamente o que não escala.

O caminho oposto: **derivar a escala inteira do `primaryColor` em runtime**. O `index.css` já usa
tokens OKLCH, que é o espaço certo para gerar hover/muted/foreground/borda com contraste previsível e
escolher texto claro/escuro automaticamente pela luminosidade. Um campo preenchido no onboarding vira
uma página coerente, sem designer no meio.

Implementação: `brand-theme.ts` converte o hex para OKLCH, gera a rampa e injeta como CSS custom
properties no escopo da landing.

### Conteúdo derivado do cadastro — sem campo novo

O onboarding do tenant **já coleta quase tudo** que uma landing precisa. Não há razão para inventar
campos de conteúdo: a página se monta a partir de dados que o cliente preencheu uma vez, no cadastro.

| Elemento da landing | Origem | Existe hoje? |
|---|---|---|
| Logo | `tenant.logoUrl` | ✅ |
| Paleta inteira | `tenant.primaryColor` (derivada em OKLCH) | ✅ |
| Nome da empresa | `tenant.name` | ✅ |
| Headline regional (*"Proteção veicular em Sorocaba"*) | `unit.city` + `unit.name` | ✅ |
| Endereço da filial | `unit.address`, `unit.city`, `unit.state` | ✅ |
| Telefone de contato | `tenant.phone` | ✅ (só do tenant — ver lacuna) |
| E-mail de contato | `tenant.email` | ✅ (idem) |
| Rodapé institucional (razão social, CNPJ, endereço) | `tenant.cnpj` + `tenant.address*` | ✅ |
| Faixas de preço | recalculadas por unidade no lookup | ✅ |

**A headline regional é o achado que mata o item.** `unit.city` gerar *"Proteção veicular em
Sorocaba"* entrega, de graça, exatamente o que uma copy customizada por filial entregaria — e escala
para 50 clientes × N filiais sem ninguém escrever uma linha.

Todos os campos são **nuláveis**. O template precisa degradar bem: sem CNPJ, o rodapé encolhe; sem
telefone, o CTA secundário some. Nada de placeholder visível.

> #### ⚠️ O DTO público é allowlist explícita, nunca a entidade
>
> A entidade `Tenant` carrega `whatsappAccessToken` e `whatsappAppSecret` (`@Convert` com
> `EncryptedStringConverter`). **Serializar `Tenant` num endpoint público seria vazamento de
> credencial**, ainda que cifrada. A landing recebe um `LandingResponse` novo, com os campos da tabela
> acima escritos um a um.
>
> O precedente correto já existe: o `TenantResponse` autenticado expõe
> `whatsappAccessTokenConfigured: boolean` em vez do token (`types.ts:53`). O DTO público segue a
> mesma disciplina, com allowlist ainda mais estreita.
>
> Note que isso **amplia deliberadamente** o que é público em relação ao `UnitPublicResponse` atual
> (hoje só branding). CNPJ, telefone, e-mail e endereço da empresa são dados de **pessoa jurídica**,
> do tipo que qualquer empresa publica no rodapé do próprio site — exposição aceitável e intencional.
> Nenhum dado de associado (`Customer`) entra nesse DTO, em nenhuma hipótese.

#### Lacuna: `Unit` não tem telefone nem e-mail

`Unit` tem `slug`, `name`, `address`, `city`, `state`, `active` e os dois campos de WhatsApp — **sem
`phone` e sem `email`**. Numa landing *por filial*, o contato exibido cai para o do tenant, que pode
ser a matriz. Para uma rede regional isso é contato errado na página de conversão.

Correção sugerida (Fase 2, migration junto com a V48): adicionar `phone` e `email` à `Unit`, com
fallback para o tenant quando nulos. Não bloqueia o go-live — bloqueia a qualidade do funil de quem
tem mais de uma filial.

### Fluxo da página

```
1. host → GET /api/v1/tenants/domain/{domain}          → tenant + branding (já existe, já é público)
2. slug → GET /public/tenants/{tenantId}/units/slug/…  → unidade (G1)
3. placa → POST …/vehicles/lookup                      → veículo + preço
4. dados → POST …/quotations                           → Quotation PENDING
```

Tratar **os 5** códigos de erro do lookup, não 2. Ver a tabela no doc de as-is — em especial que o
valor é `BLACKLISTED`, não `BLACKLIST`, e que 4 dos 5 seguem para captura de `Lead`.

### Contrato do formulário (decisão 4)

Três enums parecidos, e a documentação legada errava um deles. O payload aceita **dois**; o terceiro é
derivado no servidor e **nunca** é enviado:

| Enum | Valores | No payload? |
|---|---|---|
| `UsageType` | `PARTICULAR`, `COMERCIAL` | ✅ `usageType` |
| `ClientCategory` | `LEVE`, `UTILITARIO`, `MOTO` | ✅ `clientCategory` (dica opcional) |
| `VehicleCategory` | `NORMAL`, `ESPECIAL`, `UTILITARIO`, `MOTO` | ❌ derivado em `determineCategory` |

O passo 1 pergunta os dois, **com default pré-selecionado**:

```
Passo 1  ·  Placa  +  Tipo de veículo  +  Uso
                      ┌──────────────┐   ┌─────────────┐
                      │ ● Carro      │   │ ● Particular│  ← defaults
                      │ ○ Moto       │   │ ○ Comercial │
                      │ ○ Utilitário │   └─────────────┘
                      └──────────────┘
                       → clientCategory      → usageType
                        LEVE/MOTO/UTILITARIO  PARTICULAR/COMERCIAL
```

**Por que perguntar, já que o servidor sobrescreve.** `determineCategory` dá precedência ao
`vehicleType` do PowerCRM e ignora a dica quando ele classifica. A tentação é não perguntar — menos
campo, mais conversão. Mas quando o PowerCRM **não** classifica, o fallback sem dica manda moto para
`NORMAL`: limite FIPE de 180k em vez de 90k, e regra de preço errada. **Preço errado numa página
pública é pior que um toque a mais**, e com o default marcado a maioria passa direto.

### Painel: entregar o link pronto

`routes/tenant/unidades.tsx` hoje não mostra nem o `slug` da unidade (o campo existe em
`types.ts:59`). Com 50 clientes × N filiais, "qual é o meu link?" vira o e-mail mais frequente do
suporte. Cada linha da tela de unidades deve trazer: link completo, botão de copiar, QR code e o link
com UTM pré-montado para o anúncio. O helper `tenantHostname(slug, customDomain)` já monta o host.

E estado explícito quando falta domínio: *"ative seu domínio para liberar a página de cotação"* — não
link quebrado.

---

## Escalar para 50 clientes

O que cresce com o número de clientes **não é o código**.

### O gargalo real: DNS + certificado

Único passo genuinamente manual por cliente. Hoje são 3 passos com 2 armadilhas conhecidas:

1. cliente aponta `A`/`AAAA` de `app` para os IPs do Fly, **DNS-only** (atrás de CDN o desafio HTTP-01 falha);
2. `fly certs add app.<domínio> -a star-next-admin` — e `fly certs check` **mente** por vários minutos;
3. gravar o domínio no painel **sem** o prefixo `app.`, senão o lookup dá 404.

Somado à armadilha de diagnóstico: tenant inativo devolve o **mesmo 404** de domínio inexistente
(`getByDomain` faz `.filter(Tenant::isActive)`).

Multiplicado por 50: 50 tickets, cada um com um passo de CLI que só a plataforma executa.

**Automação proposta** (adiável — até ~10 clientes o manual documentado ainda ganha do código):

- `FlyCertificateClient` em `account/infrastructure/` — adiciona e consulta certificado via API do Fly;
- ao salvar o domínio, o backend **verifica o DNS antes** (resolve A/AAAA e compara com os IPs
  esperados) e só então pede o certificado — mata a armadilha do CDN antes de gastar tentativa do
  Let's Encrypt;
- campo `domainStatus` no `Tenant` (`PENDENTE_DNS → EMITINDO_CERT → ATIVO → FALHOU`) + job de polling,
  no padrão de `FinancialOverdueJob` / refresh do `TenantCorsOriginRegistry`;
- painel mostra o estado com a instrução do passo que falta — inclusive *"seu tenant está desativado"*,
  hoje indistinguível de domínio inexistente.

> **A confirmar antes de assumir 50 no mesmo app:** o teto de certificados por app no Fly. É o tipo de
> limite que só aparece no cliente 30.

### O que já sai de graça

- **CORS** — `TenantCorsOriginRegistry` gera `https://app.{custom_domain}` sozinho, recarga a cada
  60s, sem redeploy.
- **TLS/DNS** — mesmo host onde o painel do cliente já atende; nenhum certificado novo por causa da
  landing.
- **`tenant.active`** — o lookup por host já filtra inativo.
- **Carga** — 50 origins em memória é irrelevante; o lookup por domínio é uma query por page load,
  cacheável.

---

## Desenvolvimento local

Em produção o tenant vem do **domínio**; em dev, do **slug**. São caminhos diferentes do mesmo
`getTenantLookup()`, e isso precisa estar consciente.

```
clientea.localhost:3000/cotar/matriz
```

O `tenant-resolver.ts` trata `hostname.endsWith(".localhost")` resolvendo por slug. Chrome e Safari
resolvem `*.localhost` para 127.0.0.1 nativamente; Firefox pode exigir entrada no `/etc/hosts`. O Vite
serve na 3000 com proxy `/api → localhost:8080`.

> ⚠️ **O que funciona local não prova que o domínio próprio funciona.** O branch de dev nunca exercita
> o lookup por `custom_domain`, nem o CORS dinâmico, nem o certificado. **Teste em staging com domínio
> real antes do primeiro cliente** — é o único jeito de validar o caminho que produção usa.

## Teste de isolamento

O G1 é a razão de ser do módulo. Sem teste, é uma intenção. Suíte Playwright nova
`e2e/06-public-funnel.spec.ts`, entregue **junto** com o G1, não depois:

| # | Caso | Esperado |
|---|---|---|
| 1 | `unitId` do tenant A + `tenantId` do tenant B | **404** (não 200) |
| 2 | Dois tenants com unidade de slug `matriz` | Cada um resolve a **sua**; nenhum 500 |
| 3 | Unidade de tenant **inativo** | 404 |
| 4 | Unidade **desativada** | 404 |
| 5 | Payload com `monthlyFee` injetado | Ignorado; preço do servidor prevalece |

O caso 2 trava a regressão do bug que existe hoje em produção. Os casos 1 e 5 são o que impede alguém
de "simplificar" o gate daqui a seis meses.

## Fases

| Fase | Conteúdo | Bloqueia go-live? |
|---|---|---|
| **0** | G1 + G2 + G3 (escopo por tenant, remover finder ambíguo, rate limit em memória) + `e2e/06-public-funnel.spec.ts` | **Sim** |
| **1** | Rota `/cotar/$unitSlug` + code-splitting + `brand-theme.ts` + template + `LandingResponse` + **entidade `Lead`/`saveAsLead`** + pixel por tenant + banner de consentimento | **Sim** |
| **2** | `source`/UTM, `QuotationCreatedEvent`, `phone`/`email` na `Unit`, `.invalid`, alerta de unidade sem regra de preço | Não |
| **3** | Link + QR na tela de unidades | Não (mas evita tickets desde o cliente 1) |
| **4** | Automação de domínio/certificado | Não — só quando o volume justificar |

A Fase 1 cresceu: `Lead` e pixel+consentimento subiram da Fase 2 por consequência das decisões 3 e 5.

## Critério de aceite

**Fase 0**
- Os 5 casos de `e2e/06-public-funnel.spec.ts` passando.
- `findBySlugAndActive` **não existe mais** no código (grep vazio).
- Rate limit devolve **429 com `Retry-After`** sob carga sintética; número documentado já dividido por 2.

**Fase 1**
- Dois tenants distintos, **dois domínios reais em staging**, cotação criada na unidade certa em cada um.
- Placa sem regra de preço → mensagem de contato + `Lead` gravado em `NOVO`, visível no painel.
- Vendedor consegue mover o lead por toda a máquina de estados; `DESCARTADO` sem motivo é rejeitado.
- Bundle da landing **sem** a árvore autenticada dentro (verificar no output do build).
- Pixel não dispara antes do aceite do banner.

**Fase 2**
- `source` e UTM gravados e consultáveis.
- Vendedor do round-robin notificado na criação.
- Unidade sem regra de preço sinalizada no painel.

## Itens em aberto

Nenhum bloqueia o início do desenvolvimento.

- **Texto do consentimento LGPD** — a *decisão* de ter consentimento está fechada (decisão 5, o pixel
  o torna obrigatório). O que falta é a redação jurídica dos dois aceites: cookies (banner) e dado
  pessoal (passo 3). Precisa antes do primeiro cliente no ar, não antes do primeiro commit.
- **Números exatos do rate limit** — o desenho e o mecanismo estão fechados; calibrar na
  implementação, lembrando de dividir por 2 (decisão 1).
- **Captcha/Turnstile** — recomendação: **reativo**, não na Fase 0. Captcha cobra pedágio de conversão
  justamente em tráfego pago, e o rate limit por IP já segura volume automatizado. Deixar o ponto de
  extensão pronto no filtro, ativável por tenant sem redeploy, se houver abuso direcionado.
- **Teto de certificados por app no Fly** — confirmar antes de assumir 50 no mesmo app.

### Resolvido nas revisões

- ~~Quantos campos opcionais de conteúdo~~ → **nenhum**. A landing se monta do cadastro existente do
  tenant e da unidade (04/08).
- ~~Onde mora o estado do rate limit~~ → em memória, aceitando o 2× (decisão 1).
- ~~App único ou separado~~ → mesmo app, deploy acoplado (decisão 2).
- ~~O que fazer sem regra de preço~~ → captura `Lead` + mensagem de contato (decisão 3).
- ~~Contrato do formulário~~ → pergunta `clientCategory` + `usageType` com default (decisão 4).
- ~~Quem roda o anúncio~~ → cada cliente com seu pixel; consentimento vira obrigatório (decisão 5).
- ~~Dev local, teste de isolamento, critério de aceite~~ → seções próprias (06/08).
