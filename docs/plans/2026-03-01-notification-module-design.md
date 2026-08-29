# Design: Notification Module

> ⚠️ **DOCUMENTO HISTÓRICO — não é o desenho atual do módulo.**
>
> Descreve decisões que foram deliberadamente revertidas: `JavaMailSender` (hoje é Resend) e um envio
> fire-and-forget sem persistência (hoje toda notificação é uma linha em `notifications`, com retry e
> histórico).
>
> **O desenho vigente está em
> [`2026-08-28-notification-v2-plano-execucao.md`](2026-08-28-notification-v2-plano-execucao.md).**

## Decisoes

- **Canais:** Email (JavaMailSender) + WhatsApp (REST client generico)
- **Arquitetura:** Spring Events + @Async listeners
- **Eventos:** SinistroStatusChanged + ContractStatusChanged
- **Templates:** Thymeleaf HTML para email, texto puro para WhatsApp
- **Envio:** Assincrono com thread pool dedicado
- **WhatsApp:** Interface abstrata (WhatsAppClient) para trocar provedor sem mudar codigo

## Estrutura do Modulo

```
notification/
  api/                          (vazio por enquanto)
  application/
    service/
      NotificationService.java      orquestra: decide canal + monta mensagem
      EmailService.java             envia email via JavaMailSender + Thymeleaf
      WhatsAppService.java          envia WhatsApp via REST client
    dto/
      NotificationPayload.java      dados para montar a notificacao
    listener/
      SinistroNotificationListener.java   captura SinistroStatusChangedEvent
      ContractNotificationListener.java   captura ContractStatusChangedEvent
  domain/
    enums/
      NotificationChannel.java      EMAIL, WHATSAPP
  infrastructure/
    WhatsAppClient.java             interface REST para o provedor
```

Eventos nos modulos de origem:
- sinistro/domain/event/SinistroStatusChangedEvent.java
- contract/domain/event/ContractStatusChangedEvent.java

Templates Thymeleaf:
- src/main/resources/templates/email/sinistro-status.html
- src/main/resources/templates/email/contract-status.html

## Eventos

```java
public record SinistroStatusChangedEvent(
    UUID sinistroId, UUID customerId,
    String customerName, String customerEmail, String customerPhone,
    SinistroStatus oldStatus, SinistroStatus newStatus,
    UUID tenantId, UUID unitId
) {}

public record ContractStatusChangedEvent(
    UUID contractId, UUID customerId,
    String customerName, String customerEmail, String customerPhone,
    ContractStatus oldStatus, ContractStatus newStatus,
    UUID tenantId, UUID unitId
) {}
```

## Fluxo

```
1. SinistroService.updateStatus()
   -> publishEvent(SinistroStatusChangedEvent)

2. SinistroNotificationListener.onStatusChanged()  [@Async + @EventListener]
   -> NotificationService.notify(payload)

3. NotificationService.notify()
   -> EmailService.send(to, subject, template, variables)
   -> WhatsAppService.send(phone, message)
```

## Configuracao

```properties
# Email (SMTP)
spring.mail.host=${SMTP_HOST}
spring.mail.port=${SMTP_PORT:587}
spring.mail.username=${SMTP_USERNAME}
spring.mail.password=${SMTP_PASSWORD}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true

# WhatsApp
app.whatsapp.api-url=${WHATSAPP_API_URL}
app.whatsapp.api-token=${WHATSAPP_API_TOKEN}

# Notification
app.notification.from-email=${NOTIFICATION_FROM_EMAIL:noreply@starprotecao.com.br}
app.notification.from-name=${NOTIFICATION_FROM_NAME:Star Protecao}
```

## Templates Email

Sinistro (assuntos por status):
- EM_ANALISE -> "Seu sinistro esta em analise"
- APROVADO   -> "Seu sinistro foi aprovado"
- NEGADO     -> "Atualizacao sobre seu sinistro"
- PAGO       -> "Pagamento do sinistro realizado"

Contrato (assuntos por status):
- ACTIVE    -> "Seu contrato foi ativado"
- SUSPENDED -> "Seu contrato foi suspenso"
- CANCELLED -> "Seu contrato foi cancelado"

## Mudancas nos Modulos Existentes

SinistroService.java: adicionar ApplicationEventPublisher + publishEvent apos updateStatus
ContractService.java: mesmo padrao

Nenhuma outra mudanca. Controllers, DTOs e repositories ficam intocados.

## Resumo

- ~12 arquivos novos
- 3 arquivos modificados (SinistroService, ContractService, application-dev.properties)
