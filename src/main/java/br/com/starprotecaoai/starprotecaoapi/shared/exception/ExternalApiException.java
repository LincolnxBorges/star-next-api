package br.com.starprotecaoai.starprotecaoapi.shared.exception;

/**
 * Falha ao chamar uma API externa (FIPE/PowerCRM/etc.). Mapeada para HTTP 502 pelo
 * {@link GlobalExceptionHandler}. Reside em {@code shared/exception} (transversal) para
 * que o handler e qualquer módulo a referenciem sem depender do módulo {@code vehicle}.
 */
public class ExternalApiException extends RuntimeException {

    public ExternalApiException(String message) {
        super(message);
    }

    public ExternalApiException(String message, Throwable cause) {
        super(message, cause);
    }
}
