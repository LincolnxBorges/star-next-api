package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService.SellerContact;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadCapturedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationCreatedEvent;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Async;
import org.springframework.stereotype.Component;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

/**
 * Avisa o vendedor que o round-robin acabou de lhe entregar alguém.
 *
 * <p>Fecha o buraco descrito no as-is: a atribuição acontecia e <b>ninguém era avisado</b>. Numa
 * cotação de landing — que chega de madrugada, de anúncio, sem ninguém olhando a tela — isso é lead
 * esfriando sozinho.
 *
 * <p>{@code AFTER_COMMIT}, não {@code @EventListener} puro: cotação cujo commit falha não pode gerar
 * notificação de algo que não existe. E {@code @Async} porque e-mail e WhatsApp são I/O externo — a
 * resposta do funil público não deve esperar a Resend.
 *
 * <p>⚠️ Rodando em outra thread e fora da transação ({@code open-in-view=false}), este listener usa
 * <b>somente</b> o que vem no evento. Nada de repositório, nada de {@code SecurityContextHolder}, nada
 * de tocar em relação LAZY.
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class SellerOpportunityNotificationListener {

    private final NotificationService notificationService;

    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onQuotationCreated(QuotationCreatedEvent event) {
        log.info("Cotação {} criada (origem {}) e atribuída ao vendedor {}",
                event.quotationId(), event.source(), event.sellerId());

        notificationService.notifySellerOfNewOpportunity(
                event.tenantId(),
                event.unitId(),
                NotificationSourceType.QUOTATION,
                event.quotationId(),
                new SellerContact(event.sellerName(), event.sellerEmail(), event.sellerPhone(),
                        event.sellerNotifyEmail(), event.sellerNotifyWhatsapp()),
                "Uma nova cotação foi atribuída a você — o cliente já viu o valor.",
                event.customerName(),
                event.customerPhone(),
                event.vehiclePlate());
    }

    /**
     * A frase é deliberadamente diferente da cotação: aqui <b>não há preço</b>, o veículo não pôde ser
     * cotado e a landing prometeu ao visitante que alguém entraria em contato. A ação do vendedor é
     * outra — ligar e entender o caso, não acompanhar uma proposta —, então o aviso precisa dizer isso.
     */
    @Async("notificationExecutor")
    @TransactionalEventListener(phase = TransactionPhase.AFTER_COMMIT)
    public void onLeadCaptured(LeadCapturedEvent event) {
        if (event.sellerId() == null) {
            // Unidade sem ninguém na fila do round-robin. O lead está salvo e visível no painel para
            // quem estiver disponível — só não há a quem endereçar o aviso.
            log.info("Lead {} capturado sem vendedor atribuído (unidade {} sem fila de round-robin)",
                    event.leadId(), event.unitId());
            return;
        }

        log.info("Lead {} capturado ({}) e atribuído ao vendedor {}",
                event.leadId(), event.lookupError(), event.sellerId());

        notificationService.notifySellerOfNewOpportunity(
                event.tenantId(),
                event.unitId(),
                NotificationSourceType.LEAD,
                event.leadId(),
                new SellerContact(event.sellerName(), event.sellerEmail(), event.sellerPhone(),
                        event.sellerNotifyEmail(), event.sellerNotifyWhatsapp()),
                "Um contato da landing não pôde ser cotado (" + event.lookupError()
                        + ") e prometemos retorno. Entre em contato.",
                event.customerName(),
                event.customerPhone(),
                event.vehiclePlate());
    }
}
