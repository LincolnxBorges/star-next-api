package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O PhoneValidator aceita 10–11 dígitos sem DDI; a Cloud API exige E.164. Sem esta ponte, todo envio
 * pelo WhatsApp oficial falharia.
 */
class PhoneNumbersTest {

    @Test
    void prefixesBrazilianDdiForLocalNumbers() {
        assertThat(PhoneNumbers.toE164Br("(11) 98888-7777")).contains("5511988887777");
        assertThat(PhoneNumbers.toE164Br("1133334444")).contains("551133334444");
    }

    @Test
    void keepsNumbersThatAlreadyCarryTheDdi() {
        assertThat(PhoneNumbers.toE164Br("5511988887777")).contains("5511988887777");
        assertThat(PhoneNumbers.toE164Br("+55 (11) 3333-4444")).contains("551133334444");
    }

    /** Vazio, e não um palpite: enviar para número inventado é falha permanente, não retry. */
    @Test
    void rejectsAnythingThatIsNotAPlausibleBrazilianNumber() {
        assertThat(PhoneNumbers.toE164Br("123")).isEmpty();
        assertThat(PhoneNumbers.toE164Br("")).isEmpty();
        assertThat(PhoneNumbers.toE164Br(null)).isEmpty();
        assertThat(PhoneNumbers.toE164Br("112233445566778899")).isEmpty();
    }
}
