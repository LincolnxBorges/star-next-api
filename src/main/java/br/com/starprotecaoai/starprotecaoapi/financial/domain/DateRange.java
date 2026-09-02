package br.com.starprotecaoai.starprotecaoapi.financial.domain;

import java.time.OffsetDateTime;
import java.util.Objects;

/**
 * Janela de tempo <b>meio-aberta</b> {@code [start, end)} — o padrão de todas as agregações por período
 * do projeto (dashboard, financeiro, tools de IA).
 *
 * <p>Existe para tirar essa convenção dos comentários. Antes, "meio-aberta" era um acordo repetido em
 * javadoc a cada query e a cada caller que montava {@code start}/{@code end} soltos; um caller que
 * usasse {@code <=} no lugar de {@code <} contaria o primeiro lançamento do mês seguinte sem que nada
 * quebrasse. Com um tipo, a semântica tem um lugar onde morar e um lugar onde ser validada.
 *
 * <p>Se o {@code BusinessWindow} (fuso de negócio compartilhado) for extraído um dia, este é o record
 * que sobe para {@code shared} — o resto do módulo não muda.
 */
public record DateRange(OffsetDateTime start, OffsetDateTime end) {

    public DateRange {
        Objects.requireNonNull(start, "start é obrigatório");
        Objects.requireNonNull(end, "end é obrigatório");
        if (!end.isAfter(start)) {
            throw new IllegalArgumentException("Janela inválida: end deve ser posterior a start");
        }
    }
}
