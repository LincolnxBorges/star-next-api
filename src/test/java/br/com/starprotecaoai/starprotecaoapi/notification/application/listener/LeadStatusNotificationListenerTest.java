package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationService.SellerContact;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith(MockitoExtension.class)
class LeadStatusNotificationListenerTest {

    @Mock private NotificationService notificationService;
    @InjectMocks private LeadStatusNotificationListener listener;

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID leadId = UUID.randomUUID();
    private final UUID sellerId = UUID.randomUUID();
    private final UUID sellerUserId = UUID.randomUUID();

    private LeadStatusChangedEvent event(UUID seller, UUID sellerUser, UUID actor) {
        return new LeadStatusChangedEvent(leadId, "ABC1D23", "Maria Lead", "maria@example.com",
                "11999998888", LeadStatus.NOVO, LeadStatus.EM_CONTATO, tenantId, unitId,
                seller, sellerUser, "João Vendedor", "joao@op.com.br", "11988887777",
                true, true, actor);
    }

    /** O valor real do gatilho: outra pessoa (um MANAGER) mexeu no lead do vendedor. */
    @Test
    void notifiesTheSellerWhenSomebodyElseChangesTheirLead() {
        listener.onStatusChanged(event(sellerId, sellerUserId, UUID.randomUUID()));

        ArgumentCaptor<SellerContact> contact = ArgumentCaptor.forClass(SellerContact.class);
        verify(notificationService).notifyLeadStatusChange(eq(tenantId), eq(unitId), eq(leadId),
                contact.capture(), eq("Maria Lead"), eq("ABC1D23"),
                eq(LeadStatus.NOVO), eq(LeadStatus.EM_CONTATO));

        assertThat(contact.getValue().email()).isEqualTo("joao@op.com.br");
        assertThat(contact.getValue().notifyEmail()).isTrue();
    }

    /**
     * O próprio vendedor mudando o próprio lead é o caso de 9 em 10. E-mail para quem acabou de clicar
     * é o ruído que treina o usuário a ignorar notificações.
     */
    @Test
    void staysQuietWhenTheSellerChangesTheirOwnLead() {
        listener.onStatusChanged(event(sellerId, sellerUserId, sellerUserId));

        verifyNoInteractions(notificationService);
    }

    /** Unidade sem fila de round-robin: o lead existe, só não há a quem endereçar o aviso. */
    @Test
    void staysQuietWhenTheLeadHasNoSeller() {
        listener.onStatusChanged(event(null, null, UUID.randomUUID()));

        verifyNoInteractions(notificationService);
    }

    /** Mudança sem ator identificado (job, script) ainda notifica — não há a quem poupar de ruído. */
    @Test
    void notifiesWhenThereIsNoIdentifiedActor() {
        listener.onStatusChanged(event(sellerId, sellerUserId, null));

        verify(notificationService).notifyLeadStatusChange(any(), any(), any(), any(), any(), any(), any(), any());
    }
}
