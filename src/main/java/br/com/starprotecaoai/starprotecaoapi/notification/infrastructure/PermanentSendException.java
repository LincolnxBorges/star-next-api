package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

/**
 * Falha de envio que <b>não adianta retentar</b>: a próxima tentativa daria o mesmo resultado.
 *
 * <p>Destinatário inválido, unidade sem credencial da Cloud API, tenant sem template HSM aprovado.
 * O dispatcher a reconhece e vai direto a {@code markPermanentFailure}, sem queimar tentativas — e,
 * no caso do WhatsApp, sem queimar a reputação do número com envios que a Meta rejeita.
 *
 * <p>Não estende as exceções do {@code GlobalExceptionHandler} de propósito: isto nunca vira resposta
 * HTTP. Acontece numa thread assíncrona e sua única saída é a coluna {@code error_message}.
 */
public class PermanentSendException extends RuntimeException {

    public PermanentSendException(String message) {
        super(message);
    }
}
