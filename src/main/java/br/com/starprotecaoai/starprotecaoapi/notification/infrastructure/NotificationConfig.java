package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.context.annotation.Configuration;

import java.time.Duration;

@Getter
@Setter
@Configuration
@ConfigurationProperties(prefix = "app.notification")
public class NotificationConfig {

    private String fromEmail;
    private String fromName;

    /**
     * URL pública <b>desta API</b>, usada para montar o link "Descadastrar" do rodapé do e-mail.
     *
     * <p>Aponta para a API, e não para o painel, porque <b>não existe área do associado</b>: o painel
     * é da operadora e o funil público é anônimo. Quem serve a página de descadastro é este backend.
     *
     * <p>Vazio desliga o link — e é o default de propósito. Uma instância sem esta variável
     * configurada renderizaria "Descadastrar" apontando para {@code http://localhost:8080}, que é
     * pior do que não oferecer o link: a promessa de controle existe, mas não funciona.
     */
    private String publicBaseUrl = "";

    private Retry retry = new Retry();
    private DueReminder dueReminder = new DueReminder();

    /** Política de reentrega usada pelo {@code NotificationOutbox} (backoff) e pelo job de retry (lote). */
    @Getter
    @Setter
    public static class Retry {
        /** Tentativas totais antes de desistir. Na 4ª, a notificação vira FALHOU terminal. */
        private int maxAttempts = 4;
        /** Base do backoff exponencial: 5min → 15min → 45min (fator 3), com jitter de ±20%. */
        private Duration baseBackoff = Duration.ofMinutes(5);
        /** Teto de linhas reivindicadas por ciclo — limita o estrago de um provedor fora do ar. */
        private int batchSize = 50;
        /**
         * Janela em que o lote reivindicado fica invisível para a outra máquina. Se este processo
         * morrer num deploy da Fly, a linha volta a ser elegível sozinha ao fim do lease — sem isso,
         * um kill deixaria notificação presa em PENDENTE para sempre.
         */
        private Duration leaseDuration = Duration.ofMinutes(10);
    }

    /** Aviso de mensalidade a vencer (job diário). */
    @Getter
    @Setter
    public static class DueReminder {
        /** Quantos dias antes do vencimento o associado é avisado. */
        private int daysBefore = 3;
    }
}
