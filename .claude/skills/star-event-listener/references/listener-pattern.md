# Listener Pattern (Star Next backend)

Dois padrões reais. Escolha pelo tipo de efeito colateral.

## 1. Async — notificação (I/O externo, não bloqueia a resposta)

Real: `notification/application/listener/ContractNotificationListener.java` /
`SinistroNotificationListener.java`.

```java
package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.event.<X>StatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;

@Slf4j
@Component
@RequiredArgsConstructor
public class <X>NotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")   // executor nomeado, definido em AsyncConfig
    @EventListener
    public void onStatusChanged(<X>StatusChangedEvent event) {
        log.info("<X> {} status changed: {} -> {}",
                event.documentNumber(), event.oldStatus(), event.newStatus());
        notificationService.notify<X>StatusChange(
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.documentNumber(),
                event.newStatus());
    }
}
```

**Regra de ouro:** roda em thread do `notificationExecutor` → sem `SecurityContextHolder`/
`TenantContextHolder`. Use **apenas** os campos do `event`.

## 2. Sync — auditoria (precisa saber quem fez a ação)

Real: `audit/application/listener/AuditLogListener.java`. **Estenda** essa classe, não crie outra.

```java
@EventListener   // SÍNCRONO: mesma thread da requisição
public void on<X>StatusChanged(<X>StatusChangedEvent event) {
    UUID userId = getCurrentUserId();
    String userName = getCurrentUserName();

    auditLogService.log(
            event.tenantId(),
            AuditEntityType.<X>,           // criar valor no enum se não existir
            event.entityId(),
            event.documentNumber(),        // pode ser null (ex: financial entry)
            "STATUS_CHANGED",
            event.oldStatus().name(),
            event.newStatus().name(),
            userId,
            userName);
}
```

Helpers já existentes na classe (leem o principal autenticado da thread da requisição):

```java
private UUID getCurrentUserId() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof CustomUserDetails principal) {
        return principal.getUserId();
    }
    return null;
}

private String getCurrentUserName() {
    Authentication auth = SecurityContextHolder.getContext().getAuthentication();
    if (auth != null && auth.getPrincipal() instanceof CustomUserDetails principal) {
        return principal.getEmail();
    }
    return "SYSTEM";   // ex: evento disparado por fluxo público/anônimo
}
```

## Infra de async (contexto, não recriar)

`notification/infrastructure/AsyncConfig.java`:

```java
@Configuration
@EnableAsync
public class AsyncConfig {
    @Bean(name = "notificationExecutor")
    public Executor notificationExecutor() {
        var executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("notification-");
        executor.initialize();
        return executor;
    }
}
```

O bean `notificationExecutor` já existe — referencie-o em `@Async("notificationExecutor")`, não crie outro.

## Teste do listener (Mockito + AssertJ)

```java
@ExtendWith(MockitoExtension.class)
class <X>NotificationListenerTest {

    @Mock NotificationService notificationService;
    @InjectMocks <X>NotificationListener listener;

    @Test
    void delegatesToNotificationServiceWithEventData() {
        var event = new <X>StatusChangedEvent(/* ids, "DOC-1", nome, email, fone, OLD, NEW, tenant, unit */);

        listener.onStatusChanged(event);

        verify(notificationService).notify<X>StatusChange(
                "Fulano", "fulano@x.com", "+55...", "DOC-1", <Enum>.NEW);
    }
}
```

Para o listener **sync** de auditoria, popular o `SecurityContextHolder` com um `CustomUserDetails`
de teste antes de chamar o método, e limpar em `@AfterEach` (`SecurityContextHolder.clearContext()`),
verificando que `auditLogService.log(...)` recebeu `userId`/`userName` corretos (e `SYSTEM`/null sem contexto).
