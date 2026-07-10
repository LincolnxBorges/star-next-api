package br.com.starprotecaoai.starprotecaoapi.whatsapp.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.entity.WhatsAppFlowSession;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.enums.FlowSessionStatus;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.domain.repository.WhatsAppFlowSessionRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.mockito.ArgumentMatchers.*;
import static org.mockito.Mockito.*;

/**
 * Se o envio do Flow falha (client retorna null), a sessão PENDING recém-criada é removida — para não
 * ficar presa por 2h fazendo as mensagens seguintes caírem no ramo de "lembrete" de um Flow inexistente.
 */
@ExtendWith(MockitoExtension.class)
class WhatsAppFlowSessionSendFailureTest {

    @Mock WhatsAppFlowSessionRepository sessionRepository;
    @Mock WhatsAppCloudApiClient cloudApiClient;
    @Mock QuotationRepository quotationRepository;

    @InjectMocks WhatsAppFlowSessionService service;

    @Test
    void flowSendFailureRemovesOrphanPendingSession() {
        UUID unitId = UUID.randomUUID();
        Unit unit = mock(Unit.class);
        when(unit.getId()).thenReturn(unitId);
        Tenant tenant = mock(Tenant.class);

        when(sessionRepository.findFirstByCustomerPhoneAndUnit_IdAndStatusAndExpiresAtAfter(
                eq("5511999"), eq(unitId), eq(FlowSessionStatus.PENDING), any()))
                .thenReturn(Optional.empty());

        WhatsAppFlowSession session = mock(WhatsAppFlowSession.class);
        when(sessionRepository.saveAndFlush(any())).thenReturn(session);
        // cloudApiClient.sendFlowMessage não stubado → retorna null (falha de envio)

        boolean flowSent = service.handleIncomingMessage(unit, tenant, "5511999");

        assertFalse(flowSent);
        verify(sessionRepository).delete(session);
    }
}
