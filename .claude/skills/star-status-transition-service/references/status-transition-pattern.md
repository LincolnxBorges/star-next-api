# Status Transition Pattern (Star Next backend)

Padrão real de `QuotationService.updateStatus`. Reproduza a estrutura.

## Método de transição (canônico)

```java
@Transactional
public <X>Response updateStatus(UUID unitId, UUID entityId, UpdateStatusRequest request) {
    <Entity> entity = findEntityOrThrow(entityId, unitId);          // finder escopado

    validateStatusTransition(entity.getStatus(), request.status()); // máquina de estados

    // campo condicional por destino (regra de negócio → IllegalArgumentException)
    if (request.status() == <Enum>.REJECTED) {
        if (request.rejectionReason() == null || request.rejectionReason().isBlank()) {
            throw new IllegalArgumentException("Motivo da rejeição é obrigatório");
        }
        entity.setRejectionReason(request.rejectionReason());
    }

    <Enum> oldStatus = entity.getStatus();     // capturar ANTES de mutar
    entity.setStatus(request.status());
    entity = repository.save(entity);

    eventPublisher.publishEvent(new <Entity>StatusChangedEvent(   // APÓS o save
            entity.getId(),
            /* número do documento, se houver */ null,
            entity.getCustomer().getId(),
            entity.getCustomer().getName(),
            entity.getCustomer().getEmail(),
            entity.getCustomer().getPhone(),
            oldStatus,
            request.status(),
            entity.getTenant().getId(),
            entity.getUnit().getId()));

    // efeito de negócio acoplado — só se já for um método existente
    if (request.status() == <Enum>.CONVERTED) {
        outroService.fazAlgo(entity);
    }

    return toResponse(entity);
}

private void validateStatusTransition(<Enum> current, <Enum> target) {
    boolean valid = switch (current) {
        case PENDING  -> target == <Enum>.APPROVED || target == <Enum>.REJECTED;
        case APPROVED -> target == <Enum>.CONVERTED;
        default -> false;    // qualquer outra origem/destino é inválida
    };
    if (!valid) {
        throw new IllegalArgumentException(
                "Invalid status transition from " + current + " to " + target);
    }
}
```

## Event record

Estilo de `QuotationStatusChangedEvent` — um `record` imutável em `<modulo>/domain/event/`:

```java
package br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.event;

import br.com.starprotecaoai.starprotecaoapi.<modulo>.domain.enums.<Enum>;
import java.util.UUID;

public record <Entity>StatusChangedEvent(
        UUID entityId,
        String documentNumber,   // ex: contractNumber, claimNumber — null se não houver
        UUID customerId,
        String customerName,
        String customerEmail,
        String customerPhone,
        <Enum> oldStatus,
        <Enum> newStatus,
        UUID tenantId,
        UUID unitId
) {}
```

Inclua no evento os dados que os listeners precisam (auditoria usa `entityId`/número/status/tenant;
notificação usa nome/email/telefone do cliente). Não force o listener a recarregar a entidade.

## O outro lado: listeners (contexto, fora do escopo desta skill)

Do `AuditLogListener` — o efeito colateral vive no listener, não no service:

```java
@EventListener   // auditoria é SÍNCRONA
public void onEntityStatusChanged(<Entity>StatusChangedEvent event) {
    auditLogService.log(event.tenantId(), AuditEntityType.<X>, event.entityId(),
        event.documentNumber(), "STATUS_CHANGED",
        event.oldStatus().name(), event.newStatus().name(),
        getCurrentUserId(), getCurrentUserName());
}
```

Notificações (e-mail Resend / WhatsApp) ficam em listeners `@Async` separados
(`notification/application/listener/*`). Criar esses listeners é trabalho da skill de listener.

## Teste do service (Mockito + AssertJ)

```java
@ExtendWith(MockitoExtension.class)
class <Entity>ServiceTest {

    @Mock <Entity>Repository repository;
    @Mock ApplicationEventPublisher eventPublisher;
    @InjectMocks <Entity>Service service;

    @Test
    void validTransitionSavesAndPublishesEvent() {
        var entity = /* builder com status PENDING */;
        when(repository.findByIdAndUnitId(any(), any())).thenReturn(Optional.of(entity));
        when(repository.save(any())).thenAnswer(inv -> inv.getArgument(0));

        service.updateStatus(unitId, entityId, new UpdateStatusRequest(<Enum>.APPROVED, null));

        var captor = ArgumentCaptor.forClass(<Entity>StatusChangedEvent.class);
        verify(eventPublisher).publishEvent(captor.capture());
        assertThat(captor.getValue().oldStatus()).isEqualTo(<Enum>.PENDING);
        assertThat(captor.getValue().newStatus()).isEqualTo(<Enum>.APPROVED);
    }

    @Test
    void invalidTransitionThrowsAndPublishesNothing() {
        var entity = /* status CONVERTED (terminal) */;
        when(repository.findByIdAndUnitId(any(), any())).thenReturn(Optional.of(entity));

        assertThatThrownBy(() ->
            service.updateStatus(unitId, entityId, new UpdateStatusRequest(<Enum>.PENDING, null)))
            .isInstanceOf(IllegalArgumentException.class);

        verifyNoInteractions(eventPublisher);
        verify(repository, never()).save(any());
    }
}
```
