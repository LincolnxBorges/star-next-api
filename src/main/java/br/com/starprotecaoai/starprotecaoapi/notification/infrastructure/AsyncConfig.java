package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import lombok.extern.slf4j.Slf4j;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableAsync;
import org.springframework.scheduling.concurrent.ThreadPoolTaskExecutor;

import java.util.concurrent.Executor;

@Slf4j
@Configuration
@EnableAsync
public class AsyncConfig {

    @Bean(name = "notificationExecutor")
    public Executor notificationExecutor() {
        ThreadPoolTaskExecutor executor = new ThreadPoolTaskExecutor();
        executor.setCorePoolSize(2);
        executor.setMaxPoolSize(5);
        executor.setQueueCapacity(100);
        executor.setThreadNamePrefix("notification-");
        // Notificação é fire-and-forget: sob saturação, descartar (com log) em vez de estourar
        // TaskRejectedException para o publisher. Como os listeners disparam em AFTER_COMMIT, a
        // transação de negócio já commitou — uma rejeição nunca deve reverter a mudança de status.
        executor.setRejectedExecutionHandler((task, poolExecutor) ->
                log.warn("Notification task rejected (executor saturated: pool={}, queue={}); dropping",
                        poolExecutor.getPoolSize(), poolExecutor.getQueue().size()));
        // Não perder notificações já enfileiradas durante deploy/redeploy (Fly.io).
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
