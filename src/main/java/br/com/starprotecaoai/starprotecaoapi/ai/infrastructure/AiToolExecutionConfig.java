package br.com.starprotecaoai.starprotecaoapi.ai.infrastructure;

import com.fasterxml.jackson.databind.DeserializationFeature;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.SerializationFeature;
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.ThreadPoolExecutor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Infra do gateway de tools. Deliberadamente separada do pool de threads da API (MVC/Tomcat): a tool
 * roda num executor próprio e limitado, com o escopo passado explícito — o que já prova a independência
 * de {@code TenantContextHolder} (ThreadLocal) que o streaming SSE vai exigir na leva seguinte.
 */
@Configuration
public class AiToolExecutionConfig {

    /** Executor dedicado e limitado — protege o heap de 256MB e isola a IA do pool da API. */
    @Bean(name = "aiToolExecutor", destroyMethod = "shutdown")
    public ExecutorService aiToolExecutor() {
        AtomicInteger counter = new AtomicInteger();
        return new ThreadPoolExecutor(
                2, 4,
                60L, TimeUnit.SECONDS,
                new LinkedBlockingQueue<>(50),
                runnable -> {
                    Thread thread = new Thread(runnable, "ai-tool-" + counter.incrementAndGet());
                    thread.setDaemon(true);
                    return thread;
                },
                new ThreadPoolExecutor.AbortPolicy());
    }

    /**
     * Mapper ESTRITO só para o gateway. {@code FAIL_ON_UNKNOWN_PROPERTIES} mata prompt injection que
     * tente contrabandear {@code tenantId}/{@code unitId} no JSON dos params (campo desconhecido → erro).
     * Segue a convenção da casa (Jackson 2, {@code com.fasterxml.jackson}).
     */
    @Bean(name = "aiStrictObjectMapper")
    public ObjectMapper aiStrictObjectMapper() {
        return new ObjectMapper()
                .registerModule(new JavaTimeModule())
                // Datas em ISO-8601, não epoch: o modelo narra datas cruas (ex.: vencimento no draft de pagamento)
                // e epoch decimal levaria o LLM a errar o dia.
                .disable(SerializationFeature.WRITE_DATES_AS_TIMESTAMPS)
                .configure(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES, true);
    }
}
