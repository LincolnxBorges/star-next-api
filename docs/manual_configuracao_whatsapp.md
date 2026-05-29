# Manual de Configuração — WhatsApp Flows (Cotação via WhatsApp)

> **Versão:** 1.0  
> **Feature branch:** `feature/whatsapp-flows-quotation`  
> **Última atualização:** 2026-05-28

Este manual cobre a configuração completa do WhatsApp Flows na Star Next, desde a criação do App na Meta até a ativação por unidade.

---

## Visão geral

Quando um cliente envia qualquer mensagem para o número WhatsApp de uma unidade, o sistema responde automaticamente com um formulário interativo (Flow) que coleta placa, dados do veículo e informações pessoais. Ao final, uma **Cotação** é criada no painel com status `PENDING` e o vendedor atribuído por round-robin recebe notificação.

```
Cliente manda "Olá"
    ↓
Webhook chega no servidor → identifica a Unit pelo phone_number_id
    ↓
Servidor dispara o Flow interativo
    ↓
Cliente preenche: placa → veículo (FIPE buscada em tempo real) → dados pessoais → confirma
    ↓
Cotação criada no painel + confirmação enviada ao cliente
```

---

## Pré-requisitos

Antes de iniciar, você precisa ter:

- [ ] Conta no [Meta Business Manager](https://business.facebook.com) verificada
- [ ] Número de telefone aprovado para o WhatsApp Business (um por unidade)
- [ ] Acesso SSH ou painel de variáveis de ambiente do servidor Star Next
- [ ] Token JWT de um usuário com role **OWNER** no tenant que será configurado

---

## PARTE 1 — Configuração única no servidor

Estas configurações são feitas **uma única vez** para toda a instância da Star Next, independente de quantos tenants existem.

---

### Passo 1: Criar o App no Meta Developer Console

1. Acesse [developers.facebook.com](https://developers.facebook.com) e faça login
2. Clique em **Meus Apps → Criar App**
3. Selecione tipo: **Business**
4. Preencha o nome (ex: `Star Next WhatsApp`) e associe à sua Meta Business Account
5. Na tela do app, clique em **Adicionar Produto** → selecione **WhatsApp**
6. Anote o **App ID** e o **App Secret** (Menu → Configurações → Básico)

> **Onde fica o App Secret:**  
> Meta Developer Console → seu App → Configurações → Básico → App Secret → clique em **Mostrar**

---

### Passo 2: Gerar o par de chaves RSA

A Meta exige criptografia de ponta a ponta no exchange endpoint. Você precisa gerar um par de chaves RSA e registrar a chave pública na Meta.

Execute no terminal do servidor (ou localmente):

```bash
# Gera a chave privada (2048 bits)
openssl genrsa -out whatsapp_flows_private.pem 2048

# Extrai a chave pública
openssl rsa -in whatsapp_flows_private.pem -pubout -out whatsapp_flows_public.pem

# Converte a chave privada para base64 puro (sem headers PEM) — valor para a env var
openssl pkcs8 -topk8 -inform PEM -outform DER -in whatsapp_flows_private.pem -nocrypt \
  | base64 | tr -d '\n'
```

> **Guarde com segurança:** `whatsapp_flows_private.pem` e o valor base64 gerado.  
> A chave pública (`whatsapp_flows_public.pem`) será registrada na Meta no Passo 4.

---

### Passo 3: Definir as variáveis de ambiente no servidor

Adicione as duas variáveis abaixo ao ambiente de produção (Fly.io secrets, Docker env, etc.):

| Variável | Valor | Descrição |
|---|---|---|
| `WHATSAPP_FLOWS_RSA_PRIVATE_KEY` | `<base64 do Passo 2>` | Chave privada RSA sem headers PEM |
| `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` | `<string aleatória sua>` | Token que você escolhe para verificar o webhook |

**Exemplo no Fly.io:**
```bash
fly secrets set WHATSAPP_FLOWS_RSA_PRIVATE_KEY="MIIEvgIBADANBgkqhkiG9w..."
fly secrets set WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN="meu-token-secreto-2026"
```

**Exemplo no Docker:**
```bash
docker run ... \
  -e WHATSAPP_FLOWS_RSA_PRIVATE_KEY="MIIEvgIBADANBgkqhkiG9w..." \
  -e WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN="meu-token-secreto-2026"
```

---

### Passo 4: Registrar a chave pública RSA na Meta

1. No Meta Developer Console, vá em **WhatsApp → Configuração**
2. Role até a seção **Flows** e clique em **Gerenciar chave pública**
3. Cole o conteúdo do arquivo `whatsapp_flows_public.pem` (incluindo `-----BEGIN PUBLIC KEY-----` e `-----END PUBLIC KEY-----`)
4. Salve

---

### Passo 5: Configurar o Webhook no Meta Developer Console

1. No Meta Developer Console, vá em **WhatsApp → Configuração → Webhooks**
2. Clique em **Editar**
3. Preencha:
   - **URL de Callback:** `https://seu-dominio.com/api/v1/public/whatsapp/webhook`
   - **Token de Verificação:** o valor que você definiu em `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN`
4. Clique em **Verificar e Salvar** — a Meta fará um GET no seu endpoint para confirmar
5. Após salvar, em **Campos do Webhook**, ative: **messages**
6. Clique em **Assinar** para confirmar a assinatura do campo

> **Pré-requisito:** o servidor precisa estar rodando e acessível publicamente neste momento.  
> Para testes locais, use [ngrok](https://ngrok.com): `ngrok http 8080`

---

## PARTE 2 — Configuração por operadora (Tenant)

Estas etapas são repetidas para **cada operadora** que for ativar o WhatsApp Flows.

---

### Passo 6: Criar um System User na Meta

1. No Meta Business Manager → **Configurações** → **Usuários** → **Usuários do Sistema**
2. Clique em **Adicionar** → nome: `star-next-integration` → role: **Administrador**
3. Clique em **Gerar novo token**:
   - Selecione seu App Meta
   - Permissões: `whatsapp_business_management`, `whatsapp_business_messaging`
   - Clique em **Gerar token**
4. **Copie o token gerado** — ele não será exibido novamente

---

### Passo 7: Localizar os IDs necessários no Meta Business Manager

Você vai precisar de 3 valores:

#### WABA ID (WhatsApp Business Account ID)
Meta Business Manager → **Configurações** → **Contas de WhatsApp Business**  
→ Clique na conta → copie o **ID da conta**

#### App Secret
Meta Developer Console → seu App → **Configurações** → **Básico** → **App Secret**

#### Phone Number ID (um por unidade)
Meta Business Manager → **Configurações** → **Contas de WhatsApp Business** → sua conta  
→ **Números de telefone** → clique no número → copie o **ID do número de telefone**

---

### Passo 8: Configurar a operadora via API da Star Next

Faça um `PUT` no endpoint de atualização do tenant com as credenciais da Meta:

```http
PUT /api/v1/tenants/{tenantId}
Authorization: Bearer {jwt_token_do_owner}
Content-Type: application/json

{
  "whatsappWabaId": "123456789012345",
  "whatsappAccessToken": "EAABsbCS...token_do_system_user",
  "whatsappAppSecret": "abc123def456...app_secret"
}
```

**Resposta esperada (os campos confirmam o que foi salvo):**
```json
{
  "id": "...",
  "name": "Minha Operadora",
  "whatsappWabaId": "123456789012345",
  "whatsappFlowId": null,
  "whatsappAccessTokenConfigured": true,
  "whatsappAppSecretConfigured": true,
  ...
}
```

> **Segurança:** `whatsappAccessToken` e `whatsappAppSecret` nunca são retornados em texto claro.  
> A API retorna apenas os booleanos `...Configured` para confirmar que foram salvos.

---

### Passo 9: Registrar o Flow na WABA da operadora

Este endpoint cria o Flow na Meta e faz upload do `flow-template.json` automaticamente:

```http
POST /api/v1/tenants/{tenantId}/whatsapp/register-flow
Authorization: Bearer {jwt_token_do_owner}
```

Sem body. O servidor:
1. Valida que `waba_id` e `access_token` estão configurados
2. Cria o Flow na WABA via Meta API
3. Faz upload do `flow-template.json` (4 telas: placa → veículo → dados pessoais → resumo)
4. Salva o `flow_id` retornado no tenant

**Resposta esperada:**
```json
{
  "whatsappWabaId": "123456789012345",
  "whatsappFlowId": "987654321098765",
  "whatsappAccessTokenConfigured": true,
  ...
}
```

Anote o `whatsappFlowId` — você vai precisar dele no próximo passo.

---

### Passo 10: Publicar o Flow no Meta Flow Builder

O Flow é criado em estado **DRAFT**. Antes de publicar, revise e teste:

1. Acesse [Meta Flow Builder](https://business.facebook.com/wa/manage/flows/)
2. Encontre o flow criado (nome: `Cotação — {nome da operadora}`)
3. Clique em **Editar** para visualizar as 4 telas
4. Clique em **Testar** → **Visualizar no telefone** para testar o fluxo
5. Quando satisfeito, clique em **Publicar**

> **Atenção:** Após publicado, o Flow JSON não pode mais ser editado livremente.  
> Para alterações, será necessário criar uma nova versão.

---

### Passo 11: Configurar o número de telefone por unidade

Para cada unidade que deve receber cotações via WhatsApp:

```http
PUT /api/v1/tenants/{tenantId}/units/{unitId}
Authorization: Bearer {jwt_token_do_owner_ou_manager}
Content-Type: application/json

{
  "whatsappPhoneNumberId": "106540352242922",
  "whatsappEnabled": true
}
```

**Resposta esperada:**
```json
{
  "id": "...",
  "name": "Unidade Centro",
  "whatsappPhoneNumberId": "106540352242922",
  "whatsappEnabled": true,
  ...
}
```

> Repita este passo para cada unidade, usando o Phone Number ID correspondente ao número de cada uma.

---

## PARTE 3 — Verificação e Teste

---

### Checklist final antes de ir ao ar

**Servidor:**
- [ ] `WHATSAPP_FLOWS_RSA_PRIVATE_KEY` definida e não vazia
- [ ] `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` definida
- [ ] Servidor reiniciado após definir as env vars

**Meta Developer Console:**
- [ ] Webhook configurado e verificado (campo `messages` ativado e assinado)
- [ ] Chave pública RSA registrada na seção Flows

**Tenant (operadora):**
- [ ] `whatsappWabaId` configurado
- [ ] `whatsappAccessTokenConfigured: true` na resposta da API
- [ ] `whatsappAppSecretConfigured: true` na resposta da API
- [ ] `whatsappFlowId` preenchido (após Passo 9)
- [ ] Flow publicado no Meta Flow Builder (após Passo 10)

**Unidade:**
- [ ] `whatsappPhoneNumberId` configurado
- [ ] `whatsappEnabled: true`

---

### Teste end-to-end

1. Envie uma mensagem de texto qualquer para o número WhatsApp da unidade
2. O sistema deve responder em segundos com uma mensagem contendo um botão **"Cotar agora"**
3. Clique no botão — o Flow deve abrir dentro do WhatsApp
4. Preencha as telas: placa → confirme o veículo → dados pessoais → confirme
5. Após confirmar, verifique:
   - Mensagem de confirmação recebida no WhatsApp ("Sua cotação foi registrada...")
   - Cotação criada no painel com status `PENDING`
   - Vendedor atribuído por round-robin
   - Customer criado automaticamente

---

## Troubleshooting

### Webhook não verificado (Meta retorna erro 403)

**Causa:** O `hub.verify_token` enviado pela Meta não bate com `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN`.

**Solução:**
```bash
# Confirme o valor atual da env var
echo $WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN

# No Meta Developer Console, use exatamente o mesmo valor no campo "Token de Verificação"
```

---

### Flow não abre após mensagem recebida

**Causa possível 1:** `whatsappEnabled` está `false` na unidade.
```http
PUT /api/v1/tenants/{tenantId}/units/{unitId}
{ "whatsappEnabled": true }
```

**Causa possível 2:** `whatsappFlowId` não está preenchido no tenant.
```http
# Verifique o tenant
GET /api/v1/tenants/{tenantId}
# Se whatsappFlowId for null, execute o Passo 9
POST /api/v1/tenants/{tenantId}/whatsapp/register-flow
```

**Causa possível 3:** O `phone_number_id` no webhook não bate com o da unidade.
Verifique no painel do tenant se o `whatsappPhoneNumberId` da unidade é exatamente o mesmo exibido na Meta.

---

### Erro de decriptação no exchange endpoint (código 421)

**Causa:** A chave privada RSA não está corretamente configurada ou o formato está errado.

**Solução:**
```bash
# Valide que a env var está definida
echo $WHATSAPP_FLOWS_RSA_PRIVATE_KEY | wc -c
# Deve retornar um número alto (tipicamente > 2700 caracteres)

# Se precisar regerar, siga novamente o Passo 2 e registre a nova chave pública na Meta (Passo 4)
```

---

### Cotação não criada após conclusão do Flow

**Causa possível:** Os campos acumulados pelo Flow não chegaram ao servidor corretamente.

**O que verificar nos logs do servidor:**
```bash
# Procure por erros no WhatsAppFlowCompletionService
grep "Falha ao criar cotação\|Falha ao deserializar\|Sessão não encontrada" app.log
```

**Causa comum:** Sessão expirou durante o preenchimento (janela de 2 horas).  
O cliente precisa recomeçar — basta enviar qualquer mensagem para o número.

---

### Flow mostra "Sessão expirada" ao abrir

**Causa:** O `flow_token` referenciado no Flow não tem mais uma sessão ativa no banco.  
**Solução:** O cliente deve enviar uma nova mensagem para receber um novo Flow.

---

## Referência rápida de endpoints

| Ação | Método | Endpoint |
|---|---|---|
| Salvar credenciais da operadora | `PUT` | `/api/v1/tenants/{tenantId}` |
| Registrar Flow na WABA | `POST` | `/api/v1/tenants/{tenantId}/whatsapp/register-flow` |
| Ativar WhatsApp em uma unidade | `PUT` | `/api/v1/tenants/{tenantId}/units/{unitId}` |
| Verificação do webhook (Meta) | `GET` | `/api/v1/public/whatsapp/webhook` |
| Receber eventos (Meta) | `POST` | `/api/v1/public/whatsapp/webhook` |
| Exchange do Flow (Meta) | `POST` | `/api/v1/public/whatsapp/flows/exchange` |

---

## Referência rápida de variáveis de ambiente

| Variável | Obrigatória | Descrição |
|---|---|---|
| `WHATSAPP_FLOWS_RSA_PRIVATE_KEY` | Sim | Chave privada RSA em base64 PKCS8 (sem headers PEM) |
| `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` | Sim | Token de verificação do webhook (você escolhe) |

---

## Campos da API — referência

### `PUT /api/v1/tenants/{tenantId}` — campos WhatsApp

| Campo JSON | Tipo | Onde encontrar |
|---|---|---|
| `whatsappWabaId` | string | Meta Business Manager → Contas WhatsApp → ID da conta |
| `whatsappAccessToken` | string | Meta Business Manager → System Users → token gerado |
| `whatsappAppSecret` | string | Meta Developer Console → App → Configurações → Básico → App Secret |
| `whatsappFlowId` | string | Retornado pelo endpoint `register-flow` (ou Meta Flow Builder) |

### `PUT /api/v1/tenants/{tenantId}/units/{unitId}` — campos WhatsApp

| Campo JSON | Tipo | Onde encontrar |
|---|---|---|
| `whatsappPhoneNumberId` | string | Meta Business Manager → Conta WhatsApp → Números de telefone → ID |
| `whatsappEnabled` | boolean | `true` para ativar, `false` para pausar |
