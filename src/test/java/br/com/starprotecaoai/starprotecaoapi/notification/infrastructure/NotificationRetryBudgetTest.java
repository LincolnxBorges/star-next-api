package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.convert.DurationStyle;

import java.io.IOException;
import java.io.InputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Duration;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Trava a conta que liga <b>três</b> números que moram em arquivos diferentes e que ninguém pensaria
 * em olhar juntos: o timeout dos clientes HTTP ({@code application.properties}), o tamanho do lote e a
 * duração do lease ({@link NotificationConfig.Retry}).
 *
 * <h3>Por que isto existe</h3>
 * O {@code NotificationRetryJob} reivindica um lote com {@code FOR UPDATE SKIP LOCKED} + lease, e
 * depois despacha as linhas <b>em série, na thread do scheduler</b>. Enquanto os clientes HTTP não
 * tinham timeout, o lote não tinha pior caso — o que, ironicamente, escondia o problema. Com um teto
 * por chamada, o pior caso do lote é aritmética simples:
 *
 * <pre>
 *   batchSize × (connectTimeout + readTimeout)
 * </pre>
 *
 * <p>Se isso ultrapassar o lease, ele expira <b>com o job ainda trabalhando</b>. A outra máquina (o
 * {@code fly.toml} mantém {@code min_machines_running = 2}) então reivindica as mesmas linhas e
 * <b>envia a notificação de novo</b> — o associado recebe o aviso de sinistro duas vezes. Não é
 * lentidão: é entrega duplicada.
 *
 * <p>A margem de 30% não é enfeite. O pior caso ignora o que o job faz <i>além</i> do I/O externo (o
 * {@code findById}, o resolve de contexto, a renderização do Thymeleaf, a transição no outbox) e
 * ignora que a máquina divide 4 threads de scheduler com outros seis jobs.
 *
 * <p>⚠️ <b>Se este teste quebrou, não relaxe o limite.</b> Ele quebra exatamente quando alguém sobe
 * {@code batch-size}, afrouxa {@code spring.http.clients.read-timeout} ou encurta o lease sem refazer
 * a conta — que é o momento em que a duplicidade seria reintroduzida em silêncio, para aparecer
 * semanas depois como "cliente recebeu o e-mail duas vezes". Ajuste o outro lado da conta.
 */
class NotificationRetryBudgetTest {

    /** Fração do lease que o pior caso do lote pode ocupar. Ver o javadoc da classe. */
    private static final double MAX_LEASE_OCCUPANCY = 0.70;

    @Test
    void piorCasoDoLote_cabeNoLease() throws IOException {
        Properties props = applicationProperties();
        Duration connect = duration(props, "spring.http.clients.connect-timeout");
        Duration read = duration(props, "spring.http.clients.read-timeout");

        NotificationConfig.Retry retry = new NotificationConfig.Retry();
        Duration worstCase = connect.plus(read).multipliedBy(retry.getBatchSize());
        Duration ceiling = Duration.ofMillis(
                (long) (retry.getLeaseDuration().toMillis() * MAX_LEASE_OCCUPANCY));

        assertThat(worstCase)
                .as("""
                        Pior caso do lote (%d linhas × (%s connect + %s read) = %ds) estourou %.0f%% \
                        do lease (%ds). Com o lease expirando durante o despacho, a outra máquina \
                        reivindica as MESMAS linhas e reenvia a notificação. Reduza app.notification.\
                        retry.batch-size, aperte spring.http.clients.read-timeout ou aumente o lease \
                        — não este limite.""",
                        retry.getBatchSize(), connect, read, worstCase.toSeconds(),
                        MAX_LEASE_OCCUPANCY * 100, retry.getLeaseDuration().toSeconds())
                .isLessThanOrEqualTo(ceiling);
    }

    /**
     * O piso de timeout precisa existir de fato. Sem estas duas propriedades a fábrica default do
     * Spring espera a resposta para sempre, e o cálculo acima passaria a ser sobre um pior caso
     * infinito — que nenhuma aritmética detecta.
     */
    @Test
    void timeoutsDeSaida_estaoConfigurados() throws IOException {
        Properties props = applicationProperties();

        assertThat(duration(props, "spring.http.clients.connect-timeout")).isPositive();
        assertThat(duration(props, "spring.http.clients.read-timeout")).isPositive();
        assertThat(props.getProperty("spring.http.clients.imperative.factory"))
                .as("""
                        A fábrica HTTP precisa ficar pinada: a detecção do Spring escolhe HttpComponents \
                        só porque httpclient5 vem por transitividade do Spring AI, e uma atualização \
                        lá trocaria a stack de saída (e os defaults dela) sem ninguém perceber.""")
                .isNotBlank();
    }

    private static Duration duration(Properties props, String key) {
        String raw = props.getProperty(key);
        assertThat(raw).as("Propriedade '%s' ausente em application.properties", key).isNotBlank();
        return DurationStyle.detectAndParse(raw);
    }

    /**
     * Lê o arquivo real do {@code src/main/resources} em vez de subir um contexto Spring: o
     * invariante é sobre os valores que vão para produção, e um {@code @SpringBootTest} custaria
     * segundos para responder a mesma pergunta.
     */
    private static Properties applicationProperties() throws IOException {
        Properties props = new Properties();
        Path path = Path.of("src/main/resources/application.properties");
        if (Files.exists(path)) {
            try (InputStream in = Files.newInputStream(path)) {
                props.load(in);
            }
            return props;
        }
        try (InputStream in = NotificationRetryBudgetTest.class
                .getResourceAsStream("/application.properties")) {
            assertThat(in).as("application.properties não encontrado").isNotNull();
            props.load(in);
        }
        return props;
    }
}
