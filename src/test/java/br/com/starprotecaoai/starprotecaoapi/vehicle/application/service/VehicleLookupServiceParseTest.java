package br.com.starprotecaoai.starprotecaoapi.vehicle.application.service;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * parseFipeValue converte valores válidos e retorna null (não mais ZERO) em branco/formato inesperado —
 * o caller então trata como FIPE_NOT_FOUND em vez de cotar sobre R$ 0,00.
 */
class VehicleLookupServiceParseTest {

    @Test
    void parsesBrazilianCurrency() {
        assertThat(VehicleLookupService.parseFipeValue("R$ 42.540,00")).isEqualByComparingTo("42540.00");
        assertThat(VehicleLookupService.parseFipeValue("R$ 1.234.567,89")).isEqualByComparingTo("1234567.89");
    }

    @Test
    void returnsNullForBlankOrUnexpectedFormat() {
        assertThat(VehicleLookupService.parseFipeValue(null)).isNull();
        assertThat(VehicleLookupService.parseFipeValue("  ")).isNull();
        assertThat(VehicleLookupService.parseFipeValue("Sob consulta")).isNull();
        assertThat(VehicleLookupService.parseFipeValue("US$ 12,000.00")).isNull();
    }

    @Test
    void doesNotReturnZeroForGarbage() {
        // o bug: garbage virava ZERO e passava no limite de categoria + casava regra com faixa em 0
        BigDecimal result = VehicleLookupService.parseFipeValue("???");
        assertThat(result).isNull();
    }
}
