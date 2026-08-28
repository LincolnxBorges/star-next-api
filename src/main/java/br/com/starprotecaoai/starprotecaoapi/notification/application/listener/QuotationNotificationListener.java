package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Avisa o <b>associado</b> quando a cotação dele é aprovada ou rejeitada.
 *
 * <p>Fecha um dos buracos do as-is: havia 4 gatilhos para 9 eventos de domínio, e o associado passava
 * pela decisão da cotação sem receber nada — justamente o momento em que ele está esperando resposta.
 *
 * <p>⚠️ Rodando em outra thread e fora da transação ({@code open-in-view=false}), este listener usa
 * <b>somente</b> o que vem no evento. Nada de repositório, nada de {@code SecurityContextHolder}, nada
 * de tocar em relação LAZY.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class QuotationNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatusChanged(QuotationStatusChangedEvent event) {
        // CONVERTED é coberto pelas boas-vindas do contrato: dois e-mails na mesma transição é ruído,
        // e o de boas-vindas diz mais. EXPIRED é mecânico (job), e avisar "sua cotação venceu" sem uma
        // ação clara do outro lado só gera confusão.
        if (event.newStatus() != QuotationStatus.APPROVED && event.newStatus() != QuotationStatus.REJECTED) {
            return;
        }

        log.info("Cotação {} ({}) mudou para {}: avisando o associado",
                event.quotationId(), event.vehiclePlate(), event.newStatus());

        notificationService.notifyQuotationDecision(
                event.tenantId(),
                event.unitId(),
                event.quotationId(),
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.vehiclePlate(),
                event.newStatus());
    }
}
