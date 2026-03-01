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
