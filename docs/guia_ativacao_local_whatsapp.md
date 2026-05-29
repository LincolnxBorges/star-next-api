# Guia de Ativação Local — WhatsApp Flows

> Guia prático para testar o WhatsApp Flows no ambiente local antes de subir para produção.  
> Baseado no App Meta **"Star Next"** (App ID: `1333089522260637`) já criado.

---

## O que você já tem ✅

- App Meta criado: **Star Next** (`1333089522260637`)
- Par de chaves RSA gerado: `whatsapp_flows_private.pem` e `whatsapp_flows_public.pem`

---

## O que falta configurar

1. Proteger as chaves (`.gitignore`) ✅ — já adicionado
2. Criar o arquivo `.env.local` com as variáveis de ambiente
3. Registrar a chave pública RSA na Meta
4. Expor o servidor local via ngrok
5. Configurar o Webhook no Meta Developer Console
6. Criar o Flow manualmente no Gerenciador do WhatsApp
7. Configurar o tenant via API
8. Configurar a unidade via API
9. Testar enviando uma mensagem

---

## Passo 1 — Criar o arquivo `.env.local`

Na raiz do projeto (`star-protecao-api/`), crie o arquivo `.env.local`:

```bash
# Gera o valor base64 da chave privada a partir do arquivo .pem
grep -v "^-----" whatsapp_flows_private.pem | tr -d '\n'
```

Cole o valor gerado no arquivo `.env.local`:

```properties
# Chave privada RSA para o WhatsApp Flows (base64 PKCS8, sem headers PEM)
WHATSAPP_FLOWS_RSA_PRIVATE_KEY=MIIEvAIBADANBgkqhkiG9w0BAQEF... (valor gerado pelo comando acima)

# Token de verificação do webhook — você escolhe, anote pois vai usar no Passo 5
WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN=star-next-local-2026
```

> **Como passar para o Spring Boot localmente:**  
> No IntelliJ: Run → Edit Configurations → Environment Variables → cole as duas variáveis.  
> Ou exporte no terminal antes de rodar: `export WHATSAPP_FLOWS_RSA_PRIVATE_KEY="MIIEv..."`

---

## Passo 2 — Registrar a chave pública RSA na Meta

A Meta precisa da sua chave pública para cifrar os dados enviados ao exchange endpoint.

1. Acesse o [Meta Developer Console](https://developers.facebook.com/apps/1333089522260637)
2. No menu lateral, clique em **WhatsApp → Configuração**
3. Role a página até encontrar a seção **"Flows"**
4. Clique em **"Gerenciar chave pública"** (ou **"Adicionar chave pública"**)
5. Abra o arquivo `whatsapp_flows_public.pem` e cole **todo o conteúdo** (incluindo as linhas `-----BEGIN PUBLIC KEY-----` e `-----END PUBLIC KEY-----`):

```
-----BEGIN PUBLIC KEY-----
MIIBIjANBgkqhkiG9w0BAQEFAAOCAQ8AMIIBCgKCAQEAyZO524GockPQWcakNpWs
Zzk2b68vyw/Ql8YDTzNCQHJ0XM0nlFBPj8kJqWhRSqR15hEXYifM/lhm5j1ZJsxx
... (conteúdo completo do arquivo whatsapp_flows_public.pem)
-----END PUBLIC KEY-----
```

6. Salve

---

## Passo 3 — Expor o servidor local com ngrok

A Meta precisa de uma URL HTTPS pública para o webhook. O ngrok cria um túnel para o seu `localhost`.

**Se ainda não tem o ngrok instalado:**
```bash
brew install ngrok   # macOS
# ou baixe em https://ngrok.com/download
```

**Iniciar o túnel** (enquanto o servidor Spring Boot estiver rodando na porta 8080):
```bash
ngrok http 8080
```

O ngrok vai exibir algo como:
```
Forwarding  https://abc123.ngrok-free.app -> http://localhost:8080
```

> **Anote a URL HTTPS** (ex: `https://abc123.ngrok-free.app`). Você vai usá-la nos próximos passos.  
> Cada vez que reiniciar o ngrok, a URL muda — você precisará atualizar o webhook na Meta.

---

## Passo 4 — Subir o servidor local

Com as env vars definidas, suba o Spring Boot:

```bash
./gradlew bootRun
```

Confirme que está rodando:
```bash
curl http://localhost:8080/actuator/health
# Deve retornar: {"status":"UP"}
```

---

## Passo 5 — Configurar o Webhook no Meta Developer Console

1. Acesse [developers.facebook.com/apps/1333089522260637](https://developers.facebook.com/apps/1333089522260637)
2. No menu lateral: **WhatsApp → Configuração**
3. Na seção **Webhooks**, clique em **Editar**
4. Preencha:
   - **URL de Callback:** `https://abc123.ngrok-free.app/api/v1/public/whatsapp/webhook`
     *(substitua `abc123.ngrok-free.app` pela URL do seu ngrok)*
   - **Token de Verificação:** `star-next-local-2026`
     *(o mesmo valor que você colocou em `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN`)*
5. Clique em **Verificar e Salvar**
   - Se aparecer erro, verifique se o Spring Boot está rodando e o ngrok está ativo
6. Após salvar, na lista de **Campos do Webhook**, ative o campo **`messages`** e clique em **Assinar**

---

## Passo 6 — Criar o Flow no Gerenciador do WhatsApp

Você já está na tela correta (**Gerenciador do WhatsApp → Criar flow**).

1. **Nome:** `Cotação Star Next` (ou o nome que preferir)
2. **Categorias:** selecione **"Outro"** (ou a mais adequada)
3. **Modelo:** clique em **"Com ponto de extremidade"** (segunda aba — essencial para busca de FIPE e cálculo de preços em tempo real)
4. Clique em **Criar**

Após criar, você vai ver o editor de Flow JSON. Substitua o conteúdo padrão pelo nosso template:

5. No editor, apague todo o conteúdo existente
6. Abra o arquivo `src/main/resources/whatsapp/flow-template.json`
7. Cole todo o conteúdo no editor
8. No campo **"URL do ponto de extremidade"** (Endpoint URL), coloque:
   ```
   https://abc123.ngrok-free.app/api/v1/public/whatsapp/flows/exchange
   ```
9. Clique em **Salvar** → depois em **Publicar** (ou mantenha em **Rascunho** para testes)

> **Anote o Flow ID** exibido na URL ou nas configurações do flow — você vai precisar dele no Passo 8.

---

## Passo 7 — Obter o App Secret

Na tela do Meta Developer Console que você está (Configurações → Básico):

- **App Secret:** clique em **"Mostrar"** ao lado do campo "Chave Secreta do Aplicativo"
- Copie o valor (não compartilhe e não commite em nenhum arquivo)

> ⚠️ O App Secret apareceu visível em uma das suas telas. Recomendo clicar em **"Redefinir"** para gerar um novo e invalidar o anterior antes de continuar.

---

## Passo 8 — Configurar o tenant via API

Com o servidor rodando, faça login para obter um JWT e depois configure o tenant:

```bash
# 1. Login
curl -X POST http://localhost:8080/api/v1/auth/login \
  -H "Content-Type: application/json" \
  -d '{"email": "seu@email.com", "password": "suasenha"}'
# Salve o accessToken retornado

# 2. Configurar o tenant (substitua {tenantId} e {accessToken})
curl -X PUT http://localhost:8080/api/v1/tenants/{tenantId} \
  -H "Authorization: Bearer {accessToken}" \
  -H "Content-Type: application/json" \
  -d '{
    "whatsappWabaId": "SEU_WABA_ID",
    "whatsappAccessToken": "SEU_SYSTEM_USER_TOKEN",
    "whatsappAppSecret": "SEU_APP_SECRET",
    "whatsappFlowId": "SEU_FLOW_ID"
  }'
```

**Como obter cada valor:**

| Campo | Onde encontrar |
|---|---|
| `whatsappWabaId` | Meta Business Manager → Configurações → Contas de WhatsApp Business → ID |
| `whatsappAccessToken` | Meta Business Manager → Usuários do Sistema → token do system user |
| `whatsappAppSecret` | Meta Developer Console → App 1333089522260637 → Configurações Básicas → App Secret |
| `whatsappFlowId` | ID do flow criado no Passo 6 (visível na URL do editor) |

**Resposta esperada (confirma que as credenciais foram salvas):**
```json
{
  "whatsappWabaId": "SEU_WABA_ID",
  "whatsappFlowId": "SEU_FLOW_ID",
  "whatsappAccessTokenConfigured": true,
  "whatsappAppSecretConfigured": true
}
```

---

## Passo 9 — Configurar a unidade via API

```bash
curl -X PUT http://localhost:8080/api/v1/tenants/{tenantId}/units/{unitId} \
  -H "Authorization: Bearer {accessToken}" \
  -H "Content-Type: application/json" \
  -d '{
    "whatsappPhoneNumberId": "SEU_PHONE_NUMBER_ID",
    "whatsappEnabled": true
  }'
```

**Como obter o `whatsappPhoneNumberId`:**  
Meta Business Manager → Contas de WhatsApp Business → sua conta → **Números de telefone** → clique no número → campo **"ID do número de telefone"**

---

## Passo 10 — Testar

1. Envie qualquer mensagem (ex: "Olá") para o número WhatsApp configurado
2. Em poucos segundos você deve receber uma resposta com o botão **"Cotar agora"**
3. Clique no botão — o Flow deve abrir dentro do WhatsApp com 4 telas
4. Preencha o formulário até o fim
5. Verifique no painel (`http://localhost:8080`) se a cotação foi criada

---

## Checklist rápido antes de testar

```
[ ] WHATSAPP_FLOWS_RSA_PRIVATE_KEY definida no ambiente local
[ ] WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN definida (ex: star-next-local-2026)
[ ] Spring Boot rodando (./gradlew bootRun)
[ ] ngrok ativo (ngrok http 8080)
[ ] Webhook configurado na Meta com URL do ngrok + token correto
[ ] Campo "messages" assinado no webhook
[ ] Chave pública RSA registrada na seção Flows do Meta Developer Console
[ ] Flow criado com "Com ponto de extremidade" + JSON do template colado
[ ] URL do exchange endpoint configurada no Flow (URL do ngrok + /flows/exchange)
[ ] Tenant configurado via API (waba_id, access_token, app_secret, flow_id)
[ ] Unidade configurada via API (phone_number_id, whatsapp_enabled: true)
```

---

## Problemas comuns no ambiente local

**"Verificação falhou" ao configurar o webhook:**
- Verifique se o Spring Boot está rodando: `curl http://localhost:8080/actuator/health`
- Verifique se o ngrok está ativo e a URL está correta
- Confirme que o `WHATSAPP_FLOWS_WEBHOOK_VERIFY_TOKEN` no código bate com o que você colocou na Meta

**Flow abre mas nada acontece ao submeter a placa:**
- Verifique se a URL do exchange endpoint no Flow está apontando para o ngrok correto
- Confira nos logs do Spring Boot se o endpoint `/flows/exchange` está sendo chamado
- Se o ngrok reiniciou, a URL mudou — atualize no editor do Flow

**"Sessão expirada" ao abrir o Flow:**
- O Flow foi disparado há mais de 2h ou houve restart do servidor (banco limpo)
- Envie uma nova mensagem para disparar uma nova sessão

**Mensagem recebida mas nenhum Flow é enviado:**
- Verifique se `whatsappEnabled: true` na unidade
- Verifique se `whatsappFlowId` está preenchido no tenant
- Confirme nos logs que o `phone_number_id` da mensagem bate com o da unidade
