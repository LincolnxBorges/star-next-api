package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationConfig;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class FinancialNotificationJobTest {

    @Mock private FinancialEntryRepository financialEntryRepository;
    @Mock private NotificationService notificationService;

    private FinancialNotificationJob job() {
        return new FinancialNotificationJob(financialEntryRepository, notificationService, new NotificationConfig());
    }

    private BillingNotificationTarget target() {
        return new BillingNotificationTarget(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID(),
                "2026-0001", UUID.randomUUID(), "Maria Cliente", "maria@example.com", "11999998888",
                new BigDecimal("189.90"), OffsetDateTime.now());
    }

    @Test
    void notifiesEveryTargetOfBothWindows() {
        when(financialEntryRepository.findBillingTargets(any(), any(), any()))
                .thenReturn(List.of(target(), target()));

        job().run();

        verify(notificationService, times(2)).notifyPaymentDueSoon(any());
        verify(notificationService, times(2)).notifyPaymentOverdue(any());
    }

    @Test
    void doesNothingWhenNoEntryIsDue() {
        when(financialEntryRepository.findBillingTargets(any(), any(), any())).thenReturn(List.of());

        job().run();

        verifyNoInteractions(notificationService);
    }

    /**
     * A janela do lembrete é o dia inteiro do vencimento, {@code daysBefore} à frente — alinhada à
     * meia-noite. Sem o truncamento, "hoje + 3 dias" seria "daqui a 72 horas exatas" e a janela
     * deslizaria com o horário da execução: um lançamento que vence às 08:00 entraria ou não conforme
     * o minuto em que o job rodou.
     */
    @Test
    void dueSoonLooksAtTheWholeDayThreeDaysAhead() {
        when(financialEntryRepository.findBillingTargets(any(), any(), any())).thenReturn(List.of());

        job().notifyDueSoon();

        ArgumentCaptor<OffsetDateTime> start = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> end = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(financialEntryRepository).findBillingTargets(
                eq(FinancialEntryStatus.PENDENTE), start.capture(), end.capture());

        OffsetDateTime expected = OffsetDateTime.now().plusDays(3).truncatedTo(ChronoUnit.DAYS);
        assertThat(start.getValue()).isEqualTo(expected);
        assertThat(end.getValue()).isEqualTo(expected.plusDays(1));
    }

    /**
     * ⚠️ O aviso de vencida olha <b>só o dia anterior</b>. Sem essa janela, a primeira execução em
     * produção dispararia uma notificação para cada mensalidade vencida desde sempre — uma avalanche
     * sobre dívidas antigas, muitas já resolvidas fora do sistema.
     */
    @Test
    void overdueLooksOnlyAtYesterdayAndNeverAtTheBacklog() {
        when(financialEntryRepository.findBillingTargets(any(), any(), any())).thenReturn(List.of());

        job().notifyOverdue();

        ArgumentCaptor<OffsetDateTime> start = ArgumentCaptor.forClass(OffsetDateTime.class);
        ArgumentCaptor<OffsetDateTime> end = ArgumentCaptor.forClass(OffsetDateTime.class);
        verify(financialEntryRepository).findBillingTargets(
                eq(FinancialEntryStatus.VENCIDO), start.capture(), end.capture());

        OffsetDateTime yesterday = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.DAYS);
        assertThat(start.getValue()).isEqualTo(yesterday);
        assertThat(end.getValue()).isEqualTo(yesterday.plusDays(1));
    }
}
