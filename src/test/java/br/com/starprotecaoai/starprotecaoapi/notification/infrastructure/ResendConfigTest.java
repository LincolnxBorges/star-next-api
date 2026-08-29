package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.http.client.autoconfigure.HttpClientAutoConfiguration;
import org.springframework.boot.restclient.autoconfigure.RestClientAutoConfiguration;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Wiring do cliente de e-mail — a lacuna que o {@code StarProtecaoApiApplicationTests} não cobre: o
 * profile {@code test} não define {@code app.resend.api-key}, então lá o bean condicional nunca é
 * criado e um erro de injeção só apareceria ao subir em dev ou produção.
 *
 * <p>O que importa provar aqui é que o bean é montado <b>a partir do bean {@code RestClient.Builder}</b>
 * (e portanto herda {@code spring.http.clients.*}), e não do {@code RestClient.builder()} estático,
 * que ignoraria os timeouts.
 */
class ResendConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(
                    HttpClientAutoConfiguration.class, RestClientAutoConfiguration.class))
            .withUserConfiguration(ResendConfig.class);

    @Test
    void criaOClienteQuandoHaChave() {
        runner.withPropertyValues(
                        "app.resend.api-key=re_test",
                        "spring.http.clients.connect-timeout=5s",
                        "spring.http.clients.read-timeout=10s")
                .run(context -> assertThat(context).hasSingleBean(ResendEmailClient.class));
    }

    /**
     * Sem chave, o bean some — e o {@code EmailService} some junto, pela mesma condição, fazendo o
     * dispatcher registrar a linha como falha permanente com motivo explícito ("envio de e-mail não
     * configurado nesta instância") em vez de estourar na subida. É o comportamento de sempre; o
     * teste existe porque a troca do SDK reescreveu justamente o bean que carrega essa condição.
     */
    @Test
    void naoCriaOClienteSemChave() {
        runner.withPropertyValues("app.resend.api-key=")
                .run(context -> assertThat(context).doesNotHaveBean(ResendEmailClient.class));
    }
}
