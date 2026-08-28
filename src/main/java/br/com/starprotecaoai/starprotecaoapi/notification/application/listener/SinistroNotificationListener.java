package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class SinistroNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatusChanged(SinistroStatusChangedEvent event) {
        log.info("Sinistro {} status changed: {} -> {}", event.claimNumber(), event.oldStatus(), event.newStatus());
        notificationService.notifySinistroStatusChange(
                event.tenantId(),
                event.unitId(),
                event.sinistroId(),
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.claimNumber(),
                event.newStatus());
    }
}
