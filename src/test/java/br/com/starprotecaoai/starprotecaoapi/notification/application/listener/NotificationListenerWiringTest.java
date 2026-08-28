package br.com.starprotecaoai.starprotecaoapi.notification.application.listener;

import br.com.starprotecaoai.starprotecaoapi.audit.application.listener.AuditLogListener;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractCreatedEvent;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.event.ContractStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.financial.application.listener.ContractFinancialListener;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.LeadStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.event.QuotationStatusChangedEvent;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.event.SinistroStatusChangedEvent;
import org.junit.jupiter.api.Test;
import org.springframework.context.event.EventListener;
import org.springframework.scheduling.annotation.Async;
import org.springframework.transaction.event.TransactionPhase;
import org.springframework.transaction.event.TransactionalEventListener;

import java.lang.reflect.Method;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Trava o Fix #3: notificações (e-mail/WhatsApp) disparam apenas AFTER_COMMIT, de forma assíncrona,
 * para nunca serem enviadas por uma transação que sofre rollback. A auditoria permanece síncrona
 * (@EventListener) para gravar dentro da mesma transação da mudança de status.
 */
class NotificationListenerWiringTest {

    private Method method(Class<?> type, String name, Class<?> eventType) throws NoSuchMethodException {
        return type.getMethod(name, eventType);
    }

    @Test
    void contractNotification_firesAsyncAfterCommit() throws Exception {
        Method m = method(ContractNotificationListener.class, "onStatusChanged", ContractStatusChangedEvent.class);
        assertThat(m.isAnnotationPresent(Async.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isTrue();
        assertThat(m.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
        assertThat(m.isAnnotationPresent(EventListener.class)).isFalse();
    }

    @Test
    void sinistroNotification_firesAsyncAfterCommit() throws Exception {
        Method m = method(SinistroNotificationListener.class, "onStatusChanged", SinistroStatusChangedEvent.class);
        assertThat(m.isAnnotationPresent(Async.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isTrue();
        assertThat(m.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
        assertThat(m.isAnnotationPresent(EventListener.class)).isFalse();
    }

    @Test
    void quotationNotification_firesAsyncAfterCommit() throws Exception {
        Method m = method(QuotationNotificationListener.class, "onStatusChanged",
                QuotationStatusChangedEvent.class);
        assertAsyncAfterCommit(m);
    }

    @Test
    void leadStatusNotification_firesAsyncAfterCommit() throws Exception {
        Method m = method(LeadStatusNotificationListener.class, "onStatusChanged",
                LeadStatusChangedEvent.class);
        assertAsyncAfterCommit(m);
    }

    /**
     * O teste mais valioso deste arquivo: prova que <b>dois consumidores do mesmo
     * {@code ContractCreatedEvent} rodam em fases diferentes</b>.
     *
     * <p>O financeiro é síncrono, dentro da transação — adesão e 1ª mensalidade são dado de domínio e
     * têm que ser atômicos com a conversão. As boas-vindas são {@code @Async} + {@code AFTER_COMMIT} —
     * e-mail é I/O externo, e um rollback não pode deixar para trás um "bem-vindo" de contrato que não
     * existe. Trocar a fase de qualquer um dos dois é o erro fácil de cometer aqui.
     */
    @Test
    void contractWelcome_firesAsyncAfterCommit_whileFinancialStaysSynchronous() throws Exception {
        Method welcome = method(ContractWelcomeNotificationListener.class, "onContractCreated",
                ContractCreatedEvent.class);
        assertAsyncAfterCommit(welcome);

        Method financial = method(ContractFinancialListener.class, "onContractCreated",
                ContractCreatedEvent.class);
        assertThat(financial.isAnnotationPresent(EventListener.class)).isTrue();
        assertThat(financial.isAnnotationPresent(Async.class)).isFalse();
    }

    /** Fecha a lacuna de rastro do lead: o evento existia e nenhum listener o consumia. */
    @Test
    void leadStatusAudit_staysSynchronousInTransaction() throws Exception {
        Method m = method(AuditLogListener.class, "onLeadStatusChanged", LeadStatusChangedEvent.class);
        assertThat(m.isAnnotationPresent(EventListener.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isFalse();
        assertThat(m.isAnnotationPresent(Async.class)).isFalse();
    }

    private void assertAsyncAfterCommit(Method m) {
        assertThat(m.isAnnotationPresent(Async.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isTrue();
        assertThat(m.getAnnotation(TransactionalEventListener.class).phase())
                .isEqualTo(TransactionPhase.AFTER_COMMIT);
        assertThat(m.isAnnotationPresent(EventListener.class)).isFalse();
    }

    @Test
    void auditListener_staysSynchronousInTransaction() throws Exception {
        Method m = method(AuditLogListener.class, "onContractStatusChanged", ContractStatusChangedEvent.class);
        assertThat(m.isAnnotationPresent(EventListener.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isFalse();
        assertThat(m.isAnnotationPresent(Async.class)).isFalse();
    }

    @Test
    void financialGeneration_staysSynchronousInTransaction() throws Exception {
        // Adesão + 1ª mensalidade são dado de domínio: devem ser atômicas com a criação do contrato,
        // logo síncronas (@EventListener) e NÃO async/after-commit como as notificações.
        Method m = method(ContractFinancialListener.class, "onContractCreated", ContractCreatedEvent.class);
        assertThat(m.isAnnotationPresent(EventListener.class)).isTrue();
        assertThat(m.isAnnotationPresent(TransactionalEventListener.class)).isFalse();
        assertThat(m.isAnnotationPresent(Async.class)).isFalse();
    }
}
