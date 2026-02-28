package br.com.starprotecaoai.starprotecaoapi;

import org.springframework.boot.SpringApplication;

public class TestStarProtecaoApiApplication {

    public static void main(String[] args) {
        SpringApplication.from(StarProtecaoApiApplication::main).with(TestcontainersConfiguration.class).run(args);
    }

}
