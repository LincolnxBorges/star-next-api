package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

/**
 * O listener só pode usar o que vem no evento — roda em outra thread e fora da transação. O teste
 * reflete isso: nenhum repositório é mockado porque nenhum deveria existir aqui.
 */
@ExtendWith(MockitoExtension.class)
class QuotationNotificationListenerTest {

    @Mock private NotificationService notificationService;
    @InjectMocks private QuotationNotificationListener listener;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID quotationId = UUID.randomUUID();

    private QuotationStatusChangedEvent event(QuotationStatus newStatus) {
        return new QuotationStatusChangedEvent(quotationId, "ABC1D23", UUID.randomUUID(),
                "Maria Cliente", "maria@example.com", "11999998888",
                QuotationStatus.PENDING, newStatus, tenantId, unitId,
                "Honda Civic EXL 2021", new BigDecimal("189.90"), new BigDecimal("612.50"),
                new BigDecimal("490.00"), new BigDecimal("250.00"),
                OffsetDateTime.now().plusDays(7), "Camila Andrade");
    }

    /**
     * O listener repassa o <b>evento</b>. O service recebe o record inteiro porque o e-mail mostra a
     * proposta completa — a assinatura equivalente teria dez parâmetros posicionais.
     */
    @Test
    void notifiesTheCustomerWhenTheQuotationIsApproved() {
        QuotationStatusChangedEvent event = event(QuotationStatus.APPROVED);

        listener.onStatusChanged(event);

        verify(notificationService).notifyQuotationDecision(event);
    }

    @Test
    void notifiesTheCustomerWhenTheQuotationIsRejected() {
        QuotationStatusChangedEvent event = event(QuotationStatus.REJECTED);

        listener.onStatusChanged(event);

        verify(notificationService).notifyQuotationDecision(event);
    }

    /**
     * CONVERTED é coberto pelas boas-vindas do contrato — dois e-mails na mesma transição é ruído, e
     * o de boas-vindas diz mais. EXPIRED é mecânico (job) e não pede ação do associado.
     */
    @Test
    void staysQuietOnConvertedAndExpired() {
        listener.onStatusChanged(event(QuotationStatus.CONVERTED));
        listener.onStatusChanged(event(QuotationStatus.EXPIRED));

        verifyNoInteractions(notificationService);
    }
}
