package br.com.starprotecaoai.starprotecaoapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.scheduling.annotation.EnableScheduling;

// @EnableScheduling ativa os jobs @Scheduled (limpeza de refresh_tokens e expiração de sessões de
// WhatsApp Flow) — sem isto os @Scheduled do projeto ficam dormentes.
@EnableScheduling
@SpringBootApplication
public class StarProtecaoApiApplication {

    public static void main(String[] args) {
        ConfigurableApplicationContext context =
                SpringApplication.run(StarProtecaoApiApplication.class, args);

        // No release_command do Fly a app sobe sem servidor web só para aplicar as migrations e
        // provisionar o bootstrap admin, e precisa terminar para o deploy prosseguir. Como
        // @EnableScheduling e o @EnableAsync do AsyncConfig deixam threads NÃO-daemon vivas, a JVM
        // não encerraria ao fim do main() — a máquina de release ficaria pendurada até o timeout e
        // abortaria o deploy. Daí o encerramento explícito.
        if (context.getEnvironment().getProperty("app.release-command", Boolean.class, false)) {
            System.exit(SpringApplication.exit(context));
        }
    }

}
