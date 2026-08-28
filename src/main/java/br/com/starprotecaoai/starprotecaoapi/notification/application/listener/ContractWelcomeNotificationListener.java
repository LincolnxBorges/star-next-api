package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Dá as boas-vindas ao associado assim que o contrato nasce.
 *
 * <p><b>Por que existe:</b> o contrato é criado já {@code ACTIVE} e <b>não passa por
 * {@code updateStatus}</b> — então o {@code ContractStatusChangedEvent} nunca dispara na criação, e o
 * {@code ContractNotificationListener} nunca é acionado. O resultado era que o associado convertia,
 * pagava a adesão e não recebia nada dizendo que estava protegido.
 *
 * <p>⚠️ Este listener consome o <b>mesmo</b> {@code ContractCreatedEvent} que o
 * {@code ContractFinancialListener} — mas em fase diferente: o financeiro é síncrono, dentro da
 * transação (adesão e 1ª mensalidade são dado de domínio e têm que ser atômicos com a conversão);
 * este é {@code @Async} + {@code AFTER_COMMIT}, porque e-mail é I/O externo e um rollback não pode
 * deixar para trás um "bem-vindo" de contrato que não existe.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class ContractWelcomeNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onContractCreated(ContractCreatedEvent event) {
        log.info("Contrato {} criado: enviando boas-vindas ao associado", event.contractNumber());

        notificationService.notifyContractWelcome(
                event.tenantId(),
                event.unitId(),
                event.contractId(),
                event.customerName(),
                event.customerEmail(),
                event.customerPhone(),
                event.contractNumber(),
                event.vehiclePlate(),
                event.monthlyFee());
    }
}
