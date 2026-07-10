package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.*;

/** A falha de um canal (e-mail) não pode suprimir o outro (WhatsApp). */
@ExtendWith(MockitoExtension.class)
class NotificationServiceTest {

    @Test
    void emailFailureDoesNotSuppressWhatsApp() {
        EmailService emailService = mock(EmailService.class);
        WhatsAppService whatsAppService = mock(WhatsAppService.class);
        doThrow(new RuntimeException("boom no e-mail"))
                .when(emailService).send(any(), anyString(), anyString(), anyString(), any());

        NotificationService service = new NotificationService(Optional.of(emailService), whatsAppService);

        service.notifyContractStatusChange(UUID.randomUUID(), "Cliente", "c@x.com", "5511999",
                "2026-0001", ContractStatus.ACTIVE);

        // o WhatsApp ainda é acionado mesmo com o e-mail estourando
        verify(whatsAppService).send(eq("5511999"), anyString());
    }
}
