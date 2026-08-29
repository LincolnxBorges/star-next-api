package br.com.starprotecaoai.starprotecaoapi.customer.application.dto;

import br.com.starprotecaoai.starprotecaoapi.shared.validation.CPF;
import br.com.starprotecaoai.starprotecaoapi.shared.validation.Phone;
import jakarta.validation.constraints.Email;
import jakarta.validation.constraints.Size;

/**
 * Atualização parcial: campo nulo significa "não mexer", e é por isso que as preferências são
 * {@code Boolean} e não {@code boolean} — com o primitivo, todo PUT que não falasse de notificação
 * desligaria os dois canais do associado.
 */
public record UpdateCustomerRequest(
    @Size(max = 255) String name,
    @Email @Size(max = 255) String email,
    @Phone String phone,
    @CPF String cpf,

    /** Opt-out de e-mail (V55). O associado também desliga sozinho, pelo link do rodapé. */
    Boolean notifyEmail,

    /**
     * Opt-in de WhatsApp (V55). Ligar aqui carimba origem {@code ADMIN} e a data — a operadora está
     * declarando que colheu o consentimento fora do sistema, e é essa declaração que ela precisará
     * conseguir demonstrar à Meta e à ANPD.
     */
    Boolean notifyWhatsapp
) {}
