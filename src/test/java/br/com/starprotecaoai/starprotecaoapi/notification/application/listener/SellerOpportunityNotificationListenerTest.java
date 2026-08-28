package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService.SellerContact;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationSource;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadCapturedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleLookupError;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/**
 * O listener só pode usar o que vem no evento — roda em outra thread e fora da transação. O teste
 * reflete isso: nenhum repositório é mockado porque nenhum deveria existir aqui.
 */
@ExtendWith(MockitoExtension.class)
class SellerOpportunityNotificationListenerTest {

    @Mock private NotificationService notificationService;
    @InjectMocks private SellerOpportunityNotificationListener listener;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();

    @Test
    void quotationCreatedNotifiesTheAssignedSeller() {
        listener.onQuotationCreated(new QuotationCreatedEvent(
                UUID.randomUUID(), "ABC1D23", "Maria Cliente", "11999998888",
                new BigDecimal("189.90"),
                sellerId, "João Vendedor", "joao@op.com.br", "11988887777", true, true,
                QuotationSource.LANDING_PUBLICA, tenantId, unitId));

        ArgumentCaptor<SellerContact> contact = ArgumentCaptor.forClass(SellerContact.class);
        ArgumentCaptor<String> opportunity = ArgumentCaptor.forClass(String.class);
        verify(notificationService).notifySellerOfNewOpportunity(
                eq(tenantId), eq(unitId), eq(NotificationSourceType.QUOTATION), any(),
                contact.capture(), opportunity.capture(),
                eq("Maria Cliente"), eq("11999998888"), eq("ABC1D23"));

        assertThat(contact.getValue().email()).isEqualTo("joao@op.com.br");
        assertThat(contact.getValue().phone()).isEqualTo("11988887777");
        assertThat(contact.getValue().notifyEmail()).isTrue();
        // Cotação tem preço, e o cliente já o viu — a ação do vendedor é acompanhar a proposta.
        assertThat(opportunity.getValue()).contains("cotação");
    }

    /** As preferências do vendedor viajam no evento e chegam intactas ao service, que as honra. */
    @Test
    void sellerNotificationPreferencesTravelInTheEvent() {
        listener.onQuotationCreated(new QuotationCreatedEvent(
                UUID.randomUUID(), "ABC1D23", "Maria", "11999998888", BigDecimal.ONE,
                sellerId, "João", "joao@op.com.br", "11988887777", false, true,
                QuotationSource.MANUAL, tenantId, unitId));

        ArgumentCaptor<SellerContact> contact = ArgumentCaptor.forClass(SellerContact.class);
        verify(notificationService).notifySellerOfNewOpportunity(
                any(), any(), any(), any(), contact.capture(), any(), any(), any(), any());

        assertThat(contact.getValue().notifyEmail()).isFalse();
        assertThat(contact.getValue().notifyWhatsapp()).isTrue();
    }

    @Test
    void leadCapturedNotifiesWithADifferentMessageThanQuotation() {
        listener.onLeadCaptured(new LeadCapturedEvent(
                UUID.randomUUID(), "ZZZ9Z99", "Carlos Lead", "11977776666",
                VehicleLookupError.OVER_LIMIT,
                sellerId, "João Vendedor", "joao@op.com.br", "11988887777", true, true,
                QuotationSource.LANDING_PUBLICA, tenantId, unitId));

        ArgumentCaptor<String> opportunity = ArgumentCaptor.forClass(String.class);
        verify(notificationService).notifySellerOfNewOpportunity(
                eq(tenantId), eq(unitId), eq(NotificationSourceType.LEAD), any(),
                any(), opportunity.capture(),
                eq("Carlos Lead"), eq("11977776666"), eq("ZZZ9Z99"));

        // Não houve cotação: a landing prometeu retorno, e o vendedor precisa saber disso.
        assertThat(opportunity.getValue()).contains("não pôde ser cotado");
        assertThat(opportunity.getValue()).contains("OVER_LIMIT");
    }

    /**
     * Unidade sem fila de round-robin captura o lead mesmo assim — mas não há a quem endereçar o
     * aviso. Notificar "ninguém" não pode virar NPE nem e-mail para destinatário vazio.
     */
    @Test
    void leadWithoutSellerNotifiesNobody() {
        listener.onLeadCaptured(new LeadCapturedEvent(
                UUID.randomUUID(), "ZZZ9Z99", "Carlos Lead", "11977776666",
                VehicleLookupError.API_ERROR,
                null, null, null, null, false, false,
                QuotationSource.LANDING_PUBLICA, tenantId, unitId));

        verifyNoInteractions(notificationService);
    }
}
