package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService.SellerContact;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Avisa o vendedor quando o status de um lead dele muda.
 *
 * <p>⚠️ Rodando em outra thread e fora da transação ({@code open-in-view=false}), este listener usa
 * <b>somente</b> o que vem no evento. Nada de repositório, nada de {@code SecurityContextHolder}, nada
 * de tocar em relação LAZY.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class LeadStatusNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onStatusChanged(LeadStatusChangedEvent event) {
        if (event.sellerId() == null) {
            // Unidade sem fila de round-robin: o lead existe e está visível no painel, só não há a
            // quem endereçar o aviso. Mesma lógica de onLeadCaptured.
            log.debug("Lead {} mudou de status sem vendedor atribuído; nada a notificar", event.leadId());
            return;
        }

        // O próprio vendedor mudando o status do próprio lead é o caso de 9 em 10 — e-mail para quem
        // acabou de clicar é o ruído que treina o usuário a ignorar notificações. O valor está em
        // quando OUTRA pessoa mexe (um MANAGER descartando o lead de alguém). Para notificar sempre,
        // basta remover esta guarda; ela é o default, não uma limitação técnica.
        if (event.actorUserId() != null && event.actorUserId().equals(event.sellerUserId())) {
            log.debug("Lead {} teve o status mudado pelo próprio vendedor; sem notificação", event.leadId());
            return;
        }

        log.info("Lead {} mudou de {} para {}: avisando o vendedor {}",
                event.leadId(), event.oldStatus(), event.newStatus(), event.sellerId());

        notificationService.notifyLeadStatusChange(
                event.tenantId(),
                event.unitId(),
                event.leadId(),
                new SellerContact(event.sellerName(), event.sellerEmail(), event.sellerPhone(),
                        event.sellerNotifyEmail(), event.sellerNotifyWhatsapp()),
                event.customerName(),
                event.vehiclePlate(),
                event.oldStatus(),
                event.newStatus());
    }
}
