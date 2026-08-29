package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.ResendEmailClient;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.thymeleaf.TemplateEngine;
import org.thymeleaf.context.IContext;

import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * EmailService: (1) o envio <b>propaga</b> a exceção — quem chama é o {@code NotificationDispatcher},
 * que precisa dela para registrar a linha {@code FALHOU}; (2) o remetente usa a config white-label do
 * tenant (V33) quando presente, com fallback para o remetente global.
 */
@ExtendWith(MockitoExtension.class)
class EmailServiceTest {

    @Mock ResendEmailClient resendEmailClient;
    @Mock TemplateEngine templateEngine;
    @Mock NotificationConfig notificationConfig;

    @InjectMocks EmailService emailService;

    /**
     * Antes da v2 este método engolia tudo e logava. A justificativa ("não abortar o método assíncrono
     * e suprimir os outros canais") desapareceu quando passou a existir uma linha no banco para
     * registrar a falha — engolir aqui devolveria o módulo ao estado que a v2 conserta.
     */
    @Test
    void sendPropagatesTemplateErrors() {
        when(templateEngine.process(anyString(), any(IContext.class)))
                .thenThrow(new RuntimeException("template quebrado"));

        assertThatThrownBy(() -> emailService.send("cliente@x.com", "assunto", "contract-status",
                Map.of(), null, null, null, null))
                .isInstanceOf(RuntimeException.class)
                .hasMessageContaining("template quebrado");
    }

    @Test
    void resolveFromUsesTenantSenderWhenConfigured() {
        assertThat(emailService.resolveFrom("contato@operadorax.com.br", "Operadora X"))
                .isEqualTo("Operadora X <contato@operadorax.com.br>");
    }

    /**
     * O remetente é montado por concatenação (`Nome &lt;endereço&gt;`), e desde que o OWNER passou a poder
     * gravar esses dois campos eles são entrada de usuário num header de e-mail. O Bean Validation do
     * DTO é o portão; isto é a defesa em profundidade para o valor que já está no banco — gravado antes
     * daquela regra existir ou por um caminho que não passe por ela.
     */
    @Test
    void resolveFromStripsHeaderInjectionFromTenantSender() {
        String from = emailService.resolveFrom("contato@op.com.br>\r\nBcc: vitima@alvo.com", "Operadora\r\nX");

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

        assertThat(emailService.resolveFrom(null, null)).isEqualTo("Star Next <no-reply@starnext.com>");
    }

    /** Tenant que configurou só o endereço mantém o nome global — regra da V33. */
    @Test
    void resolveFromKeepsGlobalNameWhenTenantOnlySetTheAddress() {
        when(notificationConfig.getFromName()).thenReturn("Star Next");

        assertThat(emailService.resolveFrom("contato@operadorax.com.br", null))
                .isEqualTo("Star Next <contato@operadorax.com.br>");
    }

    /**
     * {@code List-Unsubscribe} + {@code List-Unsubscribe-Post} (RFC 2369 / RFC 8058) são o que fazem
     * Gmail e Outlook mostrarem o botão nativo de "cancelar inscrição". Não é enfeite: é
     * entregabilidade — o remetente que não o oferece colhe marcação de spam no lugar, e é ela que
     * derruba a reputação do domínio da operadora.
     */
    @Test
    void unsubscribeHeadersAskForTheOneClickPost() {
        assertThat(EmailService.unsubscribeHeaders("https://api.starnext.com.br/u/abc"))
                .containsEntry("List-Unsubscribe", "<https://api.starnext.com.br/u/abc>")
                .containsEntry("List-Unsubscribe-Post", "List-Unsubscribe=One-Click");
    }

    /**
     * Sem URL, sem header. Um {@code List-Unsubscribe} apontando para lugar nenhum é pior que a
     * ausência dele: o cliente de e-mail mostra o botão e ele falha na cara do destinatário.
     */
    @Test
    void noUnsubscribeUrlMeansNoHeaderAtAll() {
        assertThat(EmailService.unsubscribeHeaders(null)).isEmpty();
        assertThat(EmailService.unsubscribeHeaders("   ")).isEmpty();
    }
}
