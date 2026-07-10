package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import com.resend.Resend;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.IContext;

import java.util.Map;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * EmailService: (1) o envio não propaga exceções (nem de template) — para não abortar o método
 * assíncrono e suprimir os outros canais; (2) o remetente usa a config white-label do tenant (V33)
 * quando presente, com fallback para o remetente global.
 */
@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock Resend resend;
    @Mock TemplateEngine templateEngine;
    @Mock NotificationConfig notificationConfig;
    @Mock TenantRepository tenantRepository;

    @InjectMocks EmailService emailService;

    private final UUID tenantId = UUID.randomUUID();

    @Test
    void sendSwallowsTemplateErrors() {
        when(templateEngine.process(anyString(), any(IContext.class)))
                .thenThrow(new RuntimeException("template quebrado"));

        assertThatCode(() -> emailService.send(tenantId, "cliente@x.com", "assunto", "contract-status", Map.of()))
                .doesNotThrowAnyException();
    }

    @Test
    void resolveFromUsesTenantSenderWhenConfigured() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getEmailFromAddress()).thenReturn("contato@operadorax.com.br");
        when(tenant.getEmailFromName()).thenReturn("Operadora X");
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));

        assertThat(emailService.resolveFrom(tenantId)).isEqualTo("Operadora X <contato@operadorax.com.br>");
    }

    @Test
    void resolveFromFallsBackToGlobalWhenTenantHasNoConfig() {
        when(notificationConfig.getFromName()).thenReturn("Star Next");
        when(notificationConfig.getFromEmail()).thenReturn("no-reply@starnext.com");

        assertThat(emailService.resolveFrom(null)).isEqualTo("Star Next <no-reply@starnext.com>");
    }
}
