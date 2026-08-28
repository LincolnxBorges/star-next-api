package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.time.OffsetDateTime;
import java.util.List;

/**
 * Avisa o associado sobre mensalidade a vencer e mensalidade vencida.
 *
 * <h3>Por que job, e não evento</h3>
 * <ol>
 *   <li><b>O evento não dispara no caso que importa.</b> O {@code FinancialOverdueJob} marca
 *       {@code VENCIDO} com um bulk UPDATE e <b>não publica nada</b> — decisão documentada daquele
 *       módulo ("estado mecânico derivado da data"). Enriquecer o
 *       {@code FinancialEntryStatusChangedEvent} notificaria só as mudanças manuais no painel.</li>
 *   <li><b>"A vencer" não é mudança de status.</b> O lançamento continua {@code PENDENTE}. É consulta
 *       por data — e consulta por data é job.</li>
 *   <li>Mexer no {@code markOverdue} para publicar evento por linha trocaria 1 UPDATE por N SELECTs +
 *       N UPDATEs + N eventos, desfazendo aquela decisão sem ganho.</li>
 * </ol>
 *
 * <p>Roda às 04:00, <b>depois</b> do {@code FinancialOverdueJob} (03:30) — a ordem importa: é ele quem
 * coloca os lançamentos em {@code VENCIDO} que este job então encontra.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class FinancialNotificationJob {

    private final FinancialEntryRepository financialEntryRepository;
    private final NotificationService notificationService;
    private final NotificationConfig notificationConfig;

    @Scheduled(cron = "${app.notification.financial.cron:0 0 4 * * *}")
    public void run() {
        notifyDueSoon();
        notifyOverdue();
    }

    /** Lembrete N dias antes do vencimento (N configurável, default 3). */
    void notifyDueSoon() {
        int daysBefore = notificationConfig.getDueReminder().getDaysBefore();
        OffsetDateTime start = startOfDay(OffsetDateTime.now().plusDays(daysBefore));

        List<BillingNotificationTarget> targets = financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.PENDENTE, start, start.plusDays(1));

        log.info("Cobrança a vencer em {} dias: {} lançamentos", daysBefore, targets.size());
        targets.forEach(notificationService::notifyPaymentDueSoon);
    }

    /**
     * Aviso de vencida — <b>só do dia anterior</b>.
     *
     * <p>⚠️ A janela é o coração deste método. Sem ela, a primeira execução em produção dispararia uma
     * notificação para <b>cada</b> mensalidade vencida desde sempre: uma avalanche de e-mails sobre
     * dívidas antigas, muitas já resolvidas fora do sistema. Cobrança recorrente de backlog é decisão
     * de negócio, não efeito colateral de um deploy.
     */
    void notifyOverdue() {
        OffsetDateTime yesterday = startOfDay(OffsetDateTime.now().minusDays(1));

        List<BillingNotificationTarget> targets = financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.VENCIDO, yesterday, yesterday.plusDays(1));

        log.info("Cobrança vencida ontem: {} lançamentos", targets.size());
        targets.forEach(notificationService::notifyPaymentOverdue);
    }

    /**
     * Janela de um dia inteiro, alinhada à meia-noite.
     *
     * <p>Sem o truncamento, "hoje + 3 dias" seria "daqui a 72 horas exatas" e a janela deslizaria com o
     * horário da execução — um lançamento que vence às 08:00 entraria ou não conforme o minuto em que
     * o job rodou. Alinhar ao dia é o que torna a cobertura completa e a {@code dedupeKey} confiável.
     */
    private static OffsetDateTime startOfDay(OffsetDateTime moment) {
        return moment.truncatedTo(java.time.temporal.ChronoUnit.DAYS);
    }
}
