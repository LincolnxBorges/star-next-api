package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.shared.util.Sanitizer;

import java.util.Optional;

/**
 * Normalização de telefone brasileiro para E.164.
 *
 * <p>Existe porque há um descompasso real entre as duas pontas: o {@code PhoneValidator} aceita
 * 10–11 dígitos <b>sem DDI</b> (é o que o associado digita), enquanto a Cloud API da Meta exige
 * E.164. Sem esta conversão, <b>todo</b> envio pelo Cloud API falharia — e falharia com um erro
 * genérico da Meta, difícil de diagnosticar no histórico.
 *
 * <p>{@code Sanitizer.digitsOnly} só limpa; a decisão sobre o DDI é daqui.
 */
public final class PhoneNumbers {

    private PhoneNumbers() {}

    /**
     * @return o número em E.164 <b>sem</b> o {@code +} (formato que a Graph API aceita no campo
     *         {@code to}), ou {@link Optional#empty()} se o valor não é um telefone brasileiro
     *         plausível — caso em que o envio é falha permanente, não algo a retentar.
     */
    public static Optional<String> toE164Br(String raw) {
        String digits = Sanitizer.digitsOnly(raw);
        if (digits == null || digits.isBlank()) {
            return Optional.empty();
        }
        // 10 dígitos = DDD + fixo; 11 = DDD + celular com o 9. É o que o PhoneValidator já aceita.
        if (digits.length() == 10 || digits.length() == 11) {
            return Optional.of("55" + digits);
        }
        // 12/13 com DDI já presente: veio de outro caminho (webhook da Meta, importação) e passa direto.
        if ((digits.length() == 12 || digits.length() == 13) && digits.startsWith("55")) {
            return Optional.of(digits);
        }
        return Optional.empty();
    }
}
