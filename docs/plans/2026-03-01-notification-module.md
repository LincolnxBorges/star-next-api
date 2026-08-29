# Notification Module Implementation Plan

> ⚠️ **DOCUMENTO HISTÓRICO — não é o estado atual do módulo.**
>
> As 10 tasks deste plano foram integralmente executadas (`e496fd2` → `19349ba`), mas o código evoluiu
> além dele: `JavaMailSender` → Resend (`89d8329`), `@EventListener` → `@TransactionalEventListener`
> (`f0d6290`), o enum `NotificationChannel` foi removido como código morto (`1766363`) e depois
> devolvido como coluna persistida, e o `WhatsAppClient` intermediário foi substituído pela Cloud API
> oficial com credencial por tenant.
>
> **O estado atual e o desenho vigente estão em
> [`2026-08-28-notification-v2-plano-execucao.md`](2026-08-28-notification-v2-plano-execucao.md).**
> Este arquivo fica como registro de um desenho abandonado de propósito — não o reescreva.

> **For Claude:** REQUIRED SUB-SKILL: Use superpowers:executing-plans to implement this plan task-by-task.

**Goal:** Add email and WhatsApp notifications triggered by sinistro and contract status changes, using Spring Events with async listeners.

**Architecture:** Domain events published by SinistroService and ContractService are captured by async listeners in the notification module, which orchestrate sending via EmailService (JavaMailSender + Thymeleaf) and WhatsAppService (generic REST client).

**Tech Stack:** Spring Events, @Async, JavaMailSender, Thymeleaf, RestClient (WhatsApp)

**Design doc:** `docs/plans/2026-03-01-notification-module-design.md`

---

### Task 1: AsyncConfig + NotificationConfig + WhatsAppConfig

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/infrastructure/AsyncConfig.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/infrastructure/NotificationConfig.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/infrastructure/WhatsAppConfig.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/domain/enums/NotificationChannel.java`

**Step 1: Create AsyncConfig**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "notificationExecutor")
    public Executor notificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("notification-");
        executor.initialize();
        return executor;
    }
}
```

**Step 2: Create NotificationConfig**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.notification")
public class NotificationConfig {
    private String fromEmail;
    private String fromName;
}
```

**Step 3: Create WhatsAppConfig**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.whatsapp")
public class WhatsAppConfig {
    private String apiUrl;
    private String apiToken;
}
```

**Step 4: Create NotificationChannel enum**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.domain.enums;

public enum NotificationChannel {
    EMAIL,
    WHATSAPP
}
```

**Step 5: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/
git commit -m "feat(notification): add async config, notification and whatsapp config"
```

---

### Task 2: Domain events (SinistroStatusChangedEvent + ContractStatusChangedEvent)

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/domain/event/SinistroStatusChangedEvent.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/domain/event/ContractStatusChangedEvent.java`

**Step 1: Create SinistroStatusChangedEvent**

```java
package br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;

import java.util.UUID;

public record SinistroStatusChangedEvent(
        UUID sinistroId,
        String claimNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        SinistroStatus oldStatus,
        SinistroStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
```

**Step 2: Create ContractStatusChangedEvent**

```java
package br.com.starprotecaoai.starprotecaoapi.contract.domain.event;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;

import java.util.UUID;

public record ContractStatusChangedEvent(
        UUID contractId,
        String contractNumber,
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        ContractStatus oldStatus,
        ContractStatus newStatus,
        UUID tenantId,
        UUID unitId
) {}
```

**Step 3: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/domain/event/
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/domain/event/
git commit -m "feat(notification): add domain events for sinistro and contract status changes"
```

---

### Task 3: Publish events from SinistroService and ContractService

**Files:**
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/application/service/SinistroService.java`
- Modify: `src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/application/service/ContractService.java`

**Step 1: Modify SinistroService**

Add field to constructor injection (line 40-43, add after storageService):
```java
private final ApplicationEventPublisher eventPublisher;
```

Add import:
```java
import org.springframework.context.ApplicationEventPublisher;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
```

In `updateStatus()` method, after `sinistro = sinistroRepository.save(sinistro)` (line 126), add:
```java
        eventPublisher.publishEvent(new SinistroStatusChangedEvent(
                sinistro.getId(),
                sinistro.getClaimNumber(),
                sinistro.getCustomer().getId(),
                sinistro.getCustomer().getName(),
                sinistro.getCustomer().getEmail(),
                sinistro.getCustomer().getPhone(),
                current,  // capture sinistro.getStatus() BEFORE setStatus on line 125
                request.status(),
                sinistro.getTenant().getId(),
                sinistro.getUnit().getId()));
```

NOTE: Capture `oldStatus` before `sinistro.setStatus()`. Rename or save it:
- At line 104, add: `SinistroStatus oldStatus = sinistro.getStatus();`
- Use `oldStatus` instead of accessing `sinistro.getStatus()` after the change

**Step 2: Modify ContractService**

Add field (after line 25):
```java
private final ApplicationEventPublisher eventPublisher;
```

Add imports:
```java
import org.springframework.context.ApplicationEventPublisher;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
```

In `updateStatus()` method, after `contract = contractRepository.save(contract)` (line 98), add:
```java
        eventPublisher.publishEvent(new ContractStatusChangedEvent(
                contract.getId(),
                contract.getContractNumber(),
                contract.getCustomer().getId(),
                contract.getCustomer().getName(),
                contract.getCustomer().getEmail(),
                contract.getCustomer().getPhone(),
                oldStatus,
                request.status(),
                contract.getTenant().getId(),
                contract.getUnit().getId()));
```

Capture oldStatus at line 72: `ContractStatus oldStatus = contract.getStatus();`

**Step 3: Run compilation**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 4: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/sinistro/application/service/SinistroService.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/contract/application/service/ContractService.java
git commit -m "feat(notification): publish domain events on status changes"
```

---

### Task 4: EmailService

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/EmailService.java`

**Step 1: Create EmailService**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import jakarta.mail.MessagingException;
import jakarta.mail.internet.MimeMessage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.mail.javamail.MimeMessageHelper;
import org.springframework.stereotype.Service;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.Context;

import java.util.Map;

@Slf4j
@Service
@RequiredArgsConstructor
public class EmailService {

    private final JavaMailSender mailSender;
    private final TemplateEngine templateEngine;
    private final NotificationConfig notificationConfig;

    public void send(String to, String subject, String templateName, Map<String, Object> variables) {
        try {
            Context context = new Context();
            context.setVariables(variables);
            String htmlContent = templateEngine.process("email/" + templateName, context);

            MimeMessage message = mailSender.createMimeMessage();
            MimeMessageHelper helper = new MimeMessageHelper(message, true, "UTF-8");
            helper.setFrom(notificationConfig.getFromEmail(), notificationConfig.getFromName());
            helper.setTo(to);
            helper.setSubject(subject);
            helper.setText(htmlContent, true);

            mailSender.send(message);
            log.info("Email sent to {} with subject: {}", to, subject);
        } catch (MessagingException | java.io.UnsupportedEncodingException e) {
            log.error("Failed to send email to {}: {}", to, e.getMessage(), e);
        }
    }
}
```

**Step 2: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/EmailService.java
git commit -m "feat(notification): add EmailService with Thymeleaf templates"
```

---

### Task 5: WhatsAppClient + WhatsAppService

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/infrastructure/WhatsAppClient.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/WhatsAppService.java`

**Step 1: Create WhatsAppClient**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.web.client.RestClient;

import java.util.Map;

@Slf4j
@Component
public class WhatsAppClient {

    private final WhatsAppConfig config;
    private final RestClient restClient;

    public WhatsAppClient(WhatsAppConfig config) {
        this.config = config;
        this.restClient = RestClient.builder()
                .baseUrl(config.getApiUrl() != null ? config.getApiUrl() : "http://localhost")
                .build();
    }

    public void sendMessage(String phone, String message) {
        if (config.getApiUrl() == null || config.getApiUrl().isBlank()) {
            log.warn("WhatsApp API URL not configured. Skipping message to {}", phone);
            return;
        }

        try {
            restClient.post()
                    .uri("/message/sendText")
                    .header("apikey", config.getApiToken())
                    .body(Map.of(
                            "number", phone,
                            "text", message
                    ))
                    .retrieve()
                    .toBodilessEntity();
            log.info("WhatsApp message sent to {}", phone);
        } catch (Exception e) {
            log.error("Failed to send WhatsApp message to {}: {}", phone, e.getMessage(), e);
        }
    }
}
```

**Step 2: Create WhatsAppService**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.WhatsAppClient;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

@Service
@RequiredArgsConstructor
public class WhatsAppService {

    private final WhatsAppClient whatsAppClient;

    public void send(String phone, String message) {
        if (phone == null || phone.isBlank()) {
            return;
        }
        whatsAppClient.sendMessage(phone, message);
    }
}
```

**Step 3: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/infrastructure/WhatsAppClient.java
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/WhatsAppService.java
git commit -m "feat(notification): add WhatsAppClient and WhatsAppService"
```

---

### Task 6: NotificationService (orchestrator)

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/NotificationService.java`

**Step 1: Create NotificationService**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;

import java.util.Map;

@Service
@RequiredArgsConstructor
public class NotificationService {

    private final EmailService emailService;
    private final WhatsAppService whatsAppService;

    public void notifySinistroStatusChange(String customerName, String customerEmail,
                                            String customerPhone, String claimNumber,
                                            SinistroStatus newStatus) {
        String subject = sinistroEmailSubject(newStatus);
        String statusMessage = sinistroStatusMessage(newStatus);

        Map<String, Object> variables = Map.of(
                "customerName", customerName,
                "claimNumber", claimNumber,
                "statusMessage", statusMessage
        );
        emailService.send(customerEmail, subject, "sinistro-status", variables);

        String whatsAppMessage = String.format(
                "Ola %s! %s (Sinistro %s). Star Protecao.",
                customerName, statusMessage, claimNumber);
        whatsAppService.send(customerPhone, whatsAppMessage);
    }

    public void notifyContractStatusChange(String customerName, String customerEmail,
                                            String customerPhone, String contractNumber,
                                            ContractStatus newStatus) {
        String subject = contractEmailSubject(newStatus);
        String statusMessage = contractStatusMessage(newStatus);

        Map<String, Object> variables = Map.of(
                "customerName", customerName,
                "contractNumber", contractNumber,
                "statusMessage", statusMessage
        );
        emailService.send(customerEmail, subject, "contract-status", variables);

        String whatsAppMessage = String.format(
                "Ola %s! %s (Contrato %s). Star Protecao.",
                customerName, statusMessage, contractNumber);
        whatsAppService.send(customerPhone, whatsAppMessage);
    }

    private String sinistroEmailSubject(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro esta em analise";
            case APROVADO -> "Seu sinistro foi aprovado";
            case NEGADO -> "Atualizacao sobre seu sinistro";
            case PAGO -> "Pagamento do sinistro realizado";
            default -> "Atualizacao do sinistro";
        };
    }

    private String sinistroStatusMessage(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro foi recebido e esta em analise pela nossa equipe.";
            case APROVADO -> "Seu sinistro foi analisado e aprovado.";
            case NEGADO -> "Apos analise, seu sinistro nao foi aprovado. Entre em contato para mais detalhes.";
            case PAGO -> "O pagamento referente ao seu sinistro foi realizado.";
            default -> "O status do seu sinistro foi atualizado.";
        };
    }

    private String contractEmailSubject(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado";
            case SUSPENDED -> "Seu contrato foi suspenso";
            case CANCELLED -> "Seu contrato foi cancelado";
        };
    }

    private String contractStatusMessage(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado com sucesso. Voce ja esta protegido!";
            case SUSPENDED -> "Seu contrato foi suspenso temporariamente. Entre em contato para mais informacoes.";
            case CANCELLED -> "Seu contrato foi cancelado. Entre em contato caso tenha duvidas.";
        };
    }
}
```

**Step 2: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/service/NotificationService.java
git commit -m "feat(notification): add NotificationService orchestrator"
```

---

### Task 7: Event listeners

**Files:**
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/listener/SinistroNotificationListener.java`
- Create: `src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/listener/ContractNotificationListener.java`

**Step 1: Create SinistroNotificationListener**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class SinistroNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @EventListener
    public void onStatusChanged(SinistroStatusChangedEvent event) {
        log.info("Sinistro {} status changed: {} -> {}", event.claimNumber(), event.oldStatus(), event.newStatus());
        notificationService.notifySinistroStatusChange(
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.claimNumber(),
                event.newStatus());
    }
}
```

**Step 2: Create ContractNotificationListener**

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class ContractNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @EventListener
    public void onStatusChanged(ContractStatusChangedEvent event) {
        log.info("Contract {} status changed: {} -> {}", event.contractNumber(), event.oldStatus(), event.newStatus());
        notificationService.notifyContractStatusChange(
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.contractNumber(),
                event.newStatus());
    }
}
```

**Step 3: Commit**

```
git add src/main/java/br/com/starprotecaoai/starprotecaoapi/notification/application/listener/
git commit -m "feat(notification): add async event listeners for sinistro and contract"
```

---

### Task 8: Thymeleaf email templates

**Files:**
- Create: `src/main/resources/templates/email/sinistro-status.html`
- Create: `src/main/resources/templates/email/contract-status.html`

**Step 1: Create sinistro-status.html**

```html
<!DOCTYPE html>
<html xmlns:th="http://www.thymeleaf.org">
<head>
    <meta charset="UTF-8">
</head>
<body style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 20px;">
    <div style="background-color: #1a237e; color: white; padding: 20px; text-align: center; border-radius: 8px 8px 0 0;">
        <h1 style="margin: 0; font-size: 24px;">Star Protecao</h1>
    </div>
    <div style="background-color: #f5f5f5; padding: 30px; border-radius: 0 0 8px 8px;">
        <p style="font-size: 16px;">Ola, <strong th:text="${customerName}">Cliente</strong>!</p>
        <p style="font-size: 16px;" th:text="${statusMessage}">Mensagem de status</p>
        <div style="background-color: white; padding: 15px; border-radius: 4px; margin: 20px 0;">
            <p style="margin: 0; color: #666;">Numero do sinistro:</p>
            <p style="margin: 5px 0 0 0; font-size: 18px; font-weight: bold;" th:text="${claimNumber}">SIN-2026-0001</p>
        </div>
        <p style="font-size: 14px; color: #888;">Em caso de duvidas, entre em contato com a sua unidade.</p>
    </div>
</body>
</html>
```

**Step 2: Create contract-status.html**

```html
<!DOCTYPE html>
<html xmlns:th="http://www.thymeleaf.org">
<head>
    <meta charset="UTF-8">
</head>
<body style="font-family: Arial, sans-serif; max-width: 600px; margin: 0 auto; padding: 20px;">
    <div style="background-color: #1a237e; color: white; padding: 20px; text-align: center; border-radius: 8px 8px 0 0;">
        <h1 style="margin: 0; font-size: 24px;">Star Protecao</h1>
    </div>
    <div style="background-color: #f5f5f5; padding: 30px; border-radius: 0 0 8px 8px;">
        <p style="font-size: 16px;">Ola, <strong th:text="${customerName}">Cliente</strong>!</p>
        <p style="font-size: 16px;" th:text="${statusMessage}">Mensagem de status</p>
        <div style="background-color: white; padding: 15px; border-radius: 4px; margin: 20px 0;">
            <p style="margin: 0; color: #666;">Numero do contrato:</p>
            <p style="margin: 5px 0 0 0; font-size: 18px; font-weight: bold;" th:text="${contractNumber}">2026-0001</p>
        </div>
        <p style="font-size: 14px; color: #888;">Em caso de duvidas, entre em contato com a sua unidade.</p>
    </div>
</body>
</html>
```

**Step 3: Commit**

```
git add src/main/resources/templates/
git commit -m "feat(notification): add Thymeleaf email templates for sinistro and contract"
```

---

### Task 9: Configuration properties + .env

**Files:**
- Modify: `src/main/resources/application-dev.properties`
- Modify: `src/test/resources/application-test.properties`
- Modify: `.env`
- Modify: `.env.example`
- Add: `build.gradle.kts` (Thymeleaf dependency)

**Step 1: Add Thymeleaf dependency to build.gradle.kts**

Add to dependencies block:
```kotlin
implementation("org.springframework.boot:spring-boot-starter-thymeleaf")
```

**Step 2: Add properties to application-dev.properties**

Append after Swagger section:
```properties

# Email (SMTP)
spring.mail.host=${SMTP_HOST:}
spring.mail.port=${SMTP_PORT:587}
spring.mail.username=${SMTP_USERNAME:}
spring.mail.password=${SMTP_PASSWORD:}
spring.mail.properties.mail.smtp.auth=true
spring.mail.properties.mail.smtp.starttls.enable=true

# WhatsApp
app.whatsapp.api-url=${WHATSAPP_API_URL:}
app.whatsapp.api-token=${WHATSAPP_API_TOKEN:}

# Notification
app.notification.from-email=${NOTIFICATION_FROM_EMAIL:noreply@starprotecao.com.br}
app.notification.from-name=${NOTIFICATION_FROM_NAME:Star Protecao}
```

**Step 3: Add properties to application-test.properties**

Append:
```properties

# Email (test - uses spring-boot-starter-mail-test mock)
spring.mail.host=localhost
spring.mail.port=2525

# WhatsApp (disabled for tests)
app.whatsapp.api-url=
app.whatsapp.api-token=test

# Notification
app.notification.from-email=test@starprotecao.com.br
app.notification.from-name=Star Protecao Test
```

**Step 4: Add to .env**

Append:
```env

# SMTP
SMTP_HOST=
SMTP_PORT=587
SMTP_USERNAME=
SMTP_PASSWORD=

# WhatsApp
WHATSAPP_API_URL=
WHATSAPP_API_TOKEN=

# Notification
NOTIFICATION_FROM_EMAIL=noreply@starprotecao.com.br
NOTIFICATION_FROM_NAME=Star Protecao
```

**Step 5: Add to .env.example**

Append:
```env

# SMTP
SMTP_HOST=smtp.example.com
SMTP_PORT=587
SMTP_USERNAME=
SMTP_PASSWORD=

# WhatsApp
WHATSAPP_API_URL=
WHATSAPP_API_TOKEN=

# Notification
NOTIFICATION_FROM_EMAIL=noreply@starprotecao.com.br
NOTIFICATION_FROM_NAME=Star Protecao
```

**Step 6: Commit**

```
git add build.gradle.kts src/main/resources/application-dev.properties src/test/resources/application-test.properties .env.example
git commit -m "feat(notification): add SMTP, WhatsApp and notification config properties"
```

NOTE: Do NOT stage `.env` (it is gitignored).

---

### Task 10: Verify compilation and test

**Step 1: Compile**

Run: `./gradlew compileJava`
Expected: BUILD SUCCESSFUL

**Step 2: Run tests**

Run: `./gradlew test`
Expected: All existing tests pass (contextLoads may need SMTP mock — spring-boot-starter-mail-test handles this)

**Step 3: If compilation or tests fail, fix and re-run**

**Step 4: Final commit if any fixes needed**

---
