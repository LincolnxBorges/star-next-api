package br.com.starprotecaoai.starprotecaoapi.financial.domain.repository;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;

import java.math.BigDecimal;

/**
 * Uma linha das agregações de {@code FinancialEntryRepository}: o total e a contagem de um par
 * {@code (status, direction)}. Projeção tipada via {@code select new}, como em
 * {@code BillingNotificationTarget}.
 *
 * <p>Substitui o {@code List<Object[]>} que as agregações devolviam. Aquela forma obrigava cada caller
 * a saber a ordem das colunas, a fazer o cast dos enums e a normalizar o total — e três callers
 * carregavam a mesma cópia de um {@code toBigDecimal} defensivo, porque o
 * {@code coalesce(sum(amount), 0)} podia voltar como o literal inteiro.
 *
 * <p>O {@code coalesce} saiu junto: com {@code group by} não existe grupo vazio, e {@code amount} é
 * {@code NOT NULL} (V37:12), então {@code sum} só seria null se o grupo não existisse — caso em que a
 * linha também não existiria. O tratamento de null fica aqui, num lugar só, como garantia de tipo.
 */
public record FinancialAggregateRow(
        FinancialEntryStatus status,
        FinancialDirection direction,
        BigDecimal total,
        long count
) {

    public FinancialAggregateRow {
        total = total != null ? total : BigDecimal.ZERO;
    }
}
