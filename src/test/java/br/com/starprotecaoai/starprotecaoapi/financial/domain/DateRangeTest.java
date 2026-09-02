package br.com.starprotecaoai.starprotecaoapi.financial.domain;

import org.junit.jupiter.api.Test;

import java.time.OffsetDateTime;

import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.assertThatCode;

/**
 * A janela é meio-aberta {@code [start, end)} e precisa ter largura. Antes, {@code start}/{@code end}
 * viajavam soltos e uma janela invertida (ou de largura zero) só aparecia como um total zerado
 * inexplicável no painel.
 */
class DateRangeTest {

    private final OffsetDateTime now = OffsetDateTime.now();

    @Test
    void acceptsAWindowWithWidth() {
        assertThatCode(() -> new DateRange(now.minusDays(1), now)).doesNotThrowAnyException();
    }

    @Test
    void rejectsAnInvertedWindow() {
        assertThatThrownBy(() -> new DateRange(now, now.minusDays(1)))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsAZeroWidthWindow() {
        assertThatThrownBy(() -> new DateRange(now, now))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void rejectsNullBounds() {
        assertThatThrownBy(() -> new DateRange(null, now)).isInstanceOf(NullPointerException.class);
        assertThatThrownBy(() -> new DateRange(now, null)).isInstanceOf(NullPointerException.class);
    }
}
