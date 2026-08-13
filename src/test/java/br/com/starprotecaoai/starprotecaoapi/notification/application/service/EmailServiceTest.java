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

    /**
     * O remetente é montado por concatenação (`Nome &lt;endereço&gt;`), e desde que o OWNER passou a poder
     * gravar esses dois campos eles são entrada de usuário num header de e-mail. O Bean Validation do
     * DTO é o portão; isto é a defesa em profundidade para o valor que já está no banco — gravado antes
     * daquela regra existir ou por um caminho que não passe por ela.
     */
    @Test
    void resolveFromStripsHeaderInjectionFromTenantSender() {
        Tenant tenant = mock(Tenant.class);
        when(tenant.getEmailFromAddress()).thenReturn("contato@op.com.br>\r\nBcc: vitima@alvo.com");
        when(tenant.getEmailFromName()).thenReturn("Operadora\r\nX");
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));

        String from = emailService.resolveFrom(tenantId);

        // A propriedade que importa é esta: uma linha só. Sem CR/LF não há como iniciar um header novo.
        assertThat(from).doesNotContain("\r").doesNotContain("\n");
        // E exatamente um par de delimitadores — o que o próprio resolveFrom escreve.
        assertThat(from.chars().filter(c -> c == '<').count()).isEqualTo(1);
        assertThat(from.chars().filter(c -> c == '>').count()).isEqualTo(1);

        // O texto "Bcc:" SOBREVIVE, e tudo bem: sem CR/LF ele colapsa para dentro do endereço
        // (`<contato@op.com.brBcc: vitima@alvo.com>`), virando um From malformado que o Resend recusa —
        // lixo, não injeção. Sanear mais agressivamente mutilaria nome legítimo ("Operadora X" tem
        // espaço), trocando uma falha inofensiva por uma que quebra cliente honesto.
        assertThat(from).startsWith("OperadoraX <").endsWith(">");
    }

    @Test
    void resolveFromFallsBackToGlobalWhenTenantHasNoConfig() {
        when(notificationConfig.getFromName()).thenReturn("Star Next");
        when(notificationConfig.getFromEmail()).thenReturn("no-reply@starnext.com");

        assertThat(emailService.resolveFrom(null)).isEqualTo("Star Next <no-reply@starnext.com>");
    }
}
