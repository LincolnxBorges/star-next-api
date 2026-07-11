package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.OffsetDateTime;

/**
 * Marca automaticamente como {@code VENCIDO} os lançamentos {@code PENDENTE} cujo vencimento já passou.
 * Sem isto, o estado "vencido" nunca aparece sozinho — dependeria de alguém abrir cada lançamento e transicioná-lo.
 *
 * <p>Faz um UPDATE em lote (decisão de projeto): rápido e sem evento/auditoria por lançamento — VENCIDO é
 * estado mecânico derivado da data. Roda diariamente de madrugada (cron externalizável).
 */
@Slf4j
@Component
@RequiredArgsConstructor
public class FinancialOverdueJob {

    private final FinancialEntryRepository financialEntryRepository;

    @Scheduled(cron = "${app.financial-overdue.cron:0 30 3 * * *}")
    @Transactional
    public void markOverdue() {
        int updated = financialEntryRepository.markOverdue(OffsetDateTime.now());
        if (updated > 0) {
            log.info("Lançamentos financeiros marcados como VENCIDO: {}", updated);
        }
    }
}
