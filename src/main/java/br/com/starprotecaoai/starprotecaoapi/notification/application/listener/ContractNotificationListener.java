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
