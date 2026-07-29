package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.config.BootstrapAdminRunner;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.DefaultApplicationArguments;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Regressão: o bootstrap admin rodando em paralelo não pode quebrar o boot.
 *
 * <p>Como {@code BaseEntity} tem {@code @Version}, gravar a conta-âncora é um
 * {@code UPDATE ... WHERE id=? AND version=?}. Antes do advisory lock, duas máquinas subindo
 * juntas (deploy {@code bluegreen}) liam a mesma versão, uma vencia e a outra estourava
 * {@code StaleStateException} — propagada por um {@code ApplicationRunner}, isso derruba o
 * contexto e a máquina nunca fica saudável, fazendo o deploy inteiro dar rollback.
 *
 * <p>Este teste dispara N execuções simultâneas do runner contra o mesmo banco. Sem o lock ele
 * falha; com o lock, as execuções se serializam e todas terminam limpas.
 */
@SpringBootTest(properties = {
        "app.bootstrap.admin.email=bootstrap-race@test.com",
        "app.bootstrap.admin.password=senha-de-teste-1234"
})
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class BootstrapAdminRunnerConcurrencyTest {

    /** Mesmo id de V7/V9/V10 usado pelo runner. */
    private static final UUID BOOTSTRAP_USER_ID =
            UUID.fromString("a0000000-0000-0000-0000-000000000001");

    private static final int CONCURRENT_BOOTS = 4;

    @Autowired
    private BootstrapAdminRunner runner;

    @Autowired
    private UserRepository userRepository;

    @Test
    void execucoesSimultaneas_naoQuebramPorLockOtimista() throws Exception {
        CountDownLatch largada = new CountDownLatch(1);
        List<Throwable> falhas = Collections.synchronizedList(new ArrayList<>());
        ExecutorService pool = Executors.newFixedThreadPool(CONCURRENT_BOOTS);
        List<Future<?>> execucoes = new ArrayList<>();

        try {
            for (int i = 0; i < CONCURRENT_BOOTS; i++) {
                execucoes.add(pool.submit(() -> {
                    try {
                        // Solta todas as threads no mesmo instante: é a janela onde a corrida abria.
                        largada.await();
                        runner.run(new DefaultApplicationArguments());
                    } catch (Throwable t) {
                        falhas.add(t);
                    }
                }));
            }

            largada.countDown();
            for (Future<?> execucao : execucoes) {
                execucao.get(60, TimeUnit.SECONDS);
            }
        } finally {
            pool.shutdownNow();
        }

        assertThat(falhas)
                .as("nenhuma execução concorrente do bootstrap pode falhar")
                .isEmpty();

        User admin = userRepository.findById(BOOTSTRAP_USER_ID).orElseThrow();
        assertThat(admin.getEmail()).isEqualTo("bootstrap-race@test.com");
        assertThat(admin.isActive()).isTrue();
        assertThat(admin.isEmailVerified()).isTrue();
    }
}
