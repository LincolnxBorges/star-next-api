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
        // Cada task agora faz 1 SELECT + 1..2 INSERT + I/O externo, contra só I/O antes da v2.
        executor.setMaxPoolSize(8);
        executor.setQueueCapacity(500);
        executor.setThreadNamePrefix("notification-");
        // Sob saturação, descartar em vez de estourar TaskRejectedException para o publisher: como os
        // listeners disparam em AFTER_COMMIT, a transação de negócio já commitou e uma rejeição nunca
        // deve reverter a mudança de status.
        //
        // ⚠️ Este é o furo que a persistência da v2 NÃO fecha (risco R1 do plano). O enqueue acontece
        // DENTRO da task assíncrona: uma task rejeitada morre antes de existir linha no banco, e o job
        // de retry não tem o que retentar. A tabela protege contra falha de PROVEDOR, não contra
        // saturação do POOL. Daí o log.error — descarte aqui é perda real de notificação e precisa
        // aparecer no Sentry, não passar como aviso.
        //
        // A correção de verdade seria tornar o listener AFTER_COMMIT síncrono (só o INSERT, ~1ms, sem
        // I/O) e mover o @Async para o dispatch. Não foi feita agora porque exceção lançada num
        // afterCommit propaga para fora de commit() no AbstractPlatformTransactionManager — viraria
        // 500 numa request já commitada, exigindo try/catch obrigatório em cada listener. Revisitar se
        // a fila de fato saturar.
        executor.setRejectedExecutionHandler((task, poolExecutor) ->
                log.error("Notification task rejected (executor saturated: pool={}, queue={}); dropping",
                        poolExecutor.getPoolSize(), poolExecutor.getQueue().size()));
        // Não perder notificações já enfileiradas durante deploy/redeploy (Fly.io).
        executor.setWaitForTasksToCompleteOnShutdown(true);
        executor.setAwaitTerminationSeconds(30);
        executor.initialize();
        return executor;
    }
}
