package br.com.starprotecaoai.starprotecaoapi;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.scheduling.annotation.EnableScheduling;

// @EnableScheduling ativa os jobs @Scheduled (limpeza de refresh_tokens e expiração de sessões de
// WhatsApp Flow) — sem isto os @Scheduled do projeto ficam dormentes.
@EnableScheduling
@SpringBootApplication
public class StarProtecaoApiApplication {

    public static void main(String[] args) {
        SpringApplication.run(StarProtecaoApiApplication.class, args);
    }

}
