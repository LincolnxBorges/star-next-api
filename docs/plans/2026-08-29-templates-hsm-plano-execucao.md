# Plano de execução — Cadastro dos templates HSM por tenant

> Follow-up 3 do módulo `notification` v2 (ver `2026-08-28-notification-v2-plano-execucao.md`,
> "Fora de escopo", item 2).
> Escopo: **o mapa `NotificationType → template HSM aprovado` deixa de ser `INSERT` manual e passa a
> ter API, com o nome validado na WABA antes de gravar.**
>
> Data: 2026-08-29. Base: `main` em `6537496` (PRs #57, #58 e #59 mergeadas). **Sem migration.**

---

## Por que agora

O plano da v2 deixou este item de fora com uma condição explícita:

> *"UI/CRUD dos templates HSM por tenant. A V54 cria a tabela; o cadastro pode ser SQL no onboarding.
> Endpoint só faz sentido depois do primeiro tenant com templates aprovados."*

A condição se cumpriu — o deploy da v2 está na fila. E o custo do `INSERT` manual não é digitar SQL:
é **quando o erro aparece**. Um nome errado no banco só se manifesta no primeiro envio real, como
`WHATSAPP/FALHOU` no histórico de um associado, dias depois, sem ninguém olhando.

## Fase 0 — verificação da premissa (feita antes de planejar)

O follow-up 2 mudou de rumo porque a premissa escrita estava errada; a Fase 0 virou hábito.

Confirmado contra a doc da Graph API e contra o código:

| Premissa | Resultado |
|---|---|
| Existe algum CRUD/seed hoje | **Não.** `TenantWhatsAppTemplate` aparece em 4 arquivos: entidade, repositório, `TenantWhatsAppSender` e o teste dele. Nenhum `INSERT` em migration nenhuma. |
| Shape de `GET /{waba-id}/message_templates` | `data[]` com `name`, `language`, `status`, `category`, `components[]`; `paging.cursors.after`. Confirmado na doc. |
| `parameter_format` serve para detectar parâmetro nomeado | **Serve, mas não dá para usar:** é campo recente, e pedir campo inexistente na versão pinada (`v20.0`) faz a Graph responder erro 100 e reprovar a chamada inteira. Trocado pela detecção via token do placeholder. |
| `WhatsAppCloudApiException` vira 502 | **Não.** Não está mapeada no `GlobalExceptionHandler` → 500. Já é assim no `register-flow` hoje. O caminho novo lança `ExternalApiException`. |
| `hasAnyRole('OWNER','ADMIN')` bloquearia o `PLATFORM_ADMIN` | **Não bloqueia.** Há um bean `RoleHierarchy` (`SecurityConfig:113`) em que `PLATFORM_ADMIN` implica `OWNER`. Sem ele, o suporte da plataforma não conseguiria configurar no onboarding. |

## Decisões travadas

### 1. A chave do recurso é o `NotificationType`, e a operação é `PUT` (upsert)

A UNIQUE `(tenant_id, notification_type)` da V54 **não filtra por `active`**. Logo, desativar não
libera o slot. Com `POST` + 409, o operador cujo template foi reprovado e que já tem o substituto
aprovado tomaria conflito para sempre — e o 409 genérico do handler
(`"Registro já existe ou restrição violada"`) não diria o que fazer.

A coleção é um **mapa de chave fixa**: 8 tipos, uma linha por tipo. `PUT /{notificationType}` é
idempotente, não tem conflito a relatar, e de quebra elimina o IDOR — não existe `findById` solto
para alguém passar o id de outro tenant. Todos os finders são `...ByTenantIdAnd...`.

### 2. Uma regra decide se consulta a Meta: **valida quando o resultado for `active = true`**

Cobre criar, alterar e **reativar**. Reativar sem revalidar reintroduziria exatamente o mapeamento que
a Meta reprovou — que é a razão de ele ter sido desligado. Desativar e remover nunca consultam:
desativa-se justamente quando a Meta reprovou, e exigir aprovação para desligar prenderia o operador
dentro do problema.

### 3. Sem escape hatch para gravar sem validar

O único efeito de gravar um mapeamento não validado é a falha tardia que esta feature veio eliminar.
O custo de esperar a Meta voltar é de minutos, e quem tem urgência já tem saída: desativar, que não
valida. Um `?skipValidation=true` viraria o caminho padrão do front na primeira vez que a Meta desse
502, e a validação nunca mais rodaria.

Corolário obrigatório: **separar "a Meta está fora" de "seu template está errado"**. 401/403 → 400
dizendo o que arrumar (inclusive a permissão `whatsapp_business_management`); 429/5xx/timeout → 502.
Sem isso o 502 vira caixa-preta e o bypass volta a ser pedido. Só o **status code** entra na
mensagem: o corpo da Meta pode ecoar o que foi enviado, inclusive o token.

### 4. Sem V56 — nada de `meta_status`/`meta_category` em coluna

Status é dado mutável fora do nosso controle (`APPROVED → PAUSED → DISABLED` acontece sem aviso, e não
ouvimos o webhook que avisaria). Uma coluna **nasceria desatualizada** e criaria a obrigação implícita
de um job de sincronização que ninguém escreveria — coluna que mente é pior que coluna ausente. A
pergunta que ela responderia já é respondida pela chamada que `/disponiveis` faz de qualquer jeito, e
cruzar com ≤8 linhas em memória é O(8). `category` é cache de dado alheio pelo mesmo motivo: a Meta
recategoriza templates unilateralmente.

### 5. A regra de compatibilidade mora em `notification`, e é classe pura

"A Meta aprovou" e "esta plataforma consegue enviar" são perguntas diferentes: o
`TenantWhatsAppSender` monta **um** componente `body` com dois parâmetros posicionais. A convenção é
do remetente, não da Graph API — o cliente HTTP fica burro (fala protocolo, devolve metadado) e a
política fica onde está a convenção. Sem Spring e sem I/O porque é a regra mais densa da feature e a
que mais precisa de teste tabelado.

## Fases executadas

| Fase | Commit | O que entrou |
|---|---|---|
| 1 | `c5520f0` | `listMessageTemplates` no `WhatsAppCloudApiClient` (paginação por cursor, teto de páginas, tradução de erro) + 7 testes com `MockRestServiceServer` |
| 2 | `19839b3` | `WhatsAppTemplateCompatibility` (classe pura) + 33 testes tabelados |
| 3 | `100140d` | Finders no repositório, 3 DTOs, `TenantWhatsAppTemplateService` + 17 testes Mockito |
| 4 | `033ac83` | `TenantWhatsAppTemplateController` (4 endpoints) + 11 testes |
| 5 | `259d2f5` | Documentação: PARTE 2B do manual, SOP de onboarding, `CLAUDE.md`, este doc |
| 6 | `feb8bd2` | Achado da revisão do próprio diff: `@Transactional` envolvia a chamada à Meta em `listAvailable`/`upsert`, prendendo conexão do pool durante I/O externo. Removida; a linha existente passa a chegar destacada ao `save`, e o merge é provado por 4 testes de integração contra o Postgres |

Suíte: **580 testes** (eram 506). `ddl-auto=validate` continua passando — nenhuma mudança de schema.

## Armadilhas encontradas (não redescobrir)

- **`paging.next` é URL absoluta** e, com `DefaultUriBuilderFactory`, ignora o `baseUrl` do cliente.
  Segui-la furaria o override `app.whatsapp.flows.graph-api-base-url` a partir da segunda página, faria
  o `MockRestServiceServer` não casar o teste, e nos poria a requisitar um endereço vindo no corpo da
  resposta de um terceiro. Paginação usa `paging.cursors.after`. Há teste que serve um `next`
  apontando para outro host e falha se o cliente o seguir.
- **O `type` do componente vem MAIÚSCULO na definição** (`"BODY"`) e minúsculo no envio (`"body"`).
  Comparar com `equals("body")` faria todo template parecer "sem corpo".
- **Contar `{{` não serve.** A Meta permite repetir a variável: `"{{1}}, tudo bem {{1}}? {{2}}"` pede
  **dois** parâmetros. A contagem é de **índices distintos**, e o regex captura o *token* — que é o que
  distingue `{{1}}` de `{{nome}}` sem depender de `parameter_format`.
- **Cabeçalho de mídia exige o componente `header` no envio mesmo sem variável nenhuma.** A checagem é
  pelo `format`, não por placeholder.
- **Nem todo botão exige parâmetro.** `QUICK_REPLY`, `PHONE_NUMBER` e URL estática não pedem nada —
  recusá-los reprovaria template bom. Caem `COPY_CODE`, `FLOW`, `MPM`, `CATALOG` e URL com variável.
- **`example.body_text` é lista de listas**; `header_text` é lista simples. É conferência, não fonte:
  divergir do texto significa que estamos lendo errado, e recusar é melhor que gravar.
- **Nome e idioma são gravados como a Meta os reporta**, não como o operador digitou: é esse par que o
  envio manda.

## Fora de escopo, e por quê

1. **Tela no `star-protecao-admin`** — decisão do usuário; segue o padrão dos follow-ups 1 e 2.
   Spec para o front escrita em `star-protecao-admin/docs/plans/2026-08-29-notificacoes-v2-spec-backend.md`,
   cobrindo as quatro entregas (v2, opt-out, timeouts, templates).
   ✅ **Sem bloqueio.** Um review antigo do front listava como P0 que `TenantResponse`/`UnitResponse`
   omitiam os campos de WhatsApp — **está desatualizado**: os dois responses os expõem
   (`whatsappWabaId`, `whatsappFlowId`, `whatsapp*Configured`, `whatsappPhoneNumberId`,
   `whatsappEnabled`) e o `types.ts` do front já os declara. O que falta lá é só a tela.
2. **Criar/submeter o template pela API** (`POST /{waba-id}/message_templates`). Aprovação leva de
   horas a dias e envolve categoria, idioma e texto — é feature própria, não um cadastro.
3. **Auditoria do cadastro.** Trocar o mapeamento muda o comportamento de envio do tenant inteiro e
   não gera `AuditLog`. Dívida consciente: o módulo de auditoria escuta eventos de domínio, e criar um
   evento só para isto pedia decisão de escopo maior.
4. **`WhatsAppCloudApiException` continua virando 500** no `register-flow` (não está mapeada no
   `GlobalExceptionHandler`). Achado pré-existente, fix de duas linhas — `extends ExternalApiException`
   —, mas mudaria o status de um endpoint que não é desta feature.
5. **Tratar template pausado/reprovado no caminho de envio.** Hoje a Meta rejeita e a linha vira
   `FALHOU` com o motivo dela. Classificar isso no `NotificationDispatcher` é follow-up separado.
6. **Rastrear a janela de 24h** (`last_inbound_at`) — item 1 do "fora de escopo" da v2, segue aberto.

## Verificação end-to-end (manual, com WABA real)

1. Tenant sem `whatsappWabaId` → `GET /disponiveis` responde 400 dizendo o que configurar.
2. `GET /disponiveis` com WABA real → lista os templates com `compativel` e `motivo`.
3. `PUT /templates/SINISTRO_STATUS` com nome inexistente → 400; com o nome certo em `en_US` → 400
   dizendo em que idiomas existe; com o template aprovado de 2 variáveis → 200.
4. `PUT` de novo com `active=false` → 200 **sem** chamar a Meta (conferir no log que não houve
   requisição à Graph).
5. `PUT` reativando com um template que a Meta reprovou → 400 com o status dela.
6. Como MANAGER → 403. Com JWT de outro tenant → 403.
7. Disparar uma mudança de status de sinistro real e conferir `WHATSAPP/ENVIADO` em
   `GET /tenants/{t}/units/{u}/notifications`.
