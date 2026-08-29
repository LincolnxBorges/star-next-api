package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

@Slf4j
@Component
@RequiredArgsConstructor
public class ContractNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatusChanged(ContractStatusChangedEvent event) {
        log.info("Contract {} status changed: {} -> {}", event.contractNumber(), event.oldStatus(), event.newStatus());
        notificationService.notifyContractStatusChange(
                event.tenantId(),
                event.unitId(),
                event.contractId(),
                event.customerId(),
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.contractNumber(),
                event.newStatus());
    }
}
