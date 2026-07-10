package br.com.starprotecaoai.starprotecaoapi.shared.exception;

/**
 * Falha de autenticação no login/refresh (credenciais inválidas, refresh token inválido/expirado/
 * revogado). Mapeada para HTTP 401 pelo {@link GlobalExceptionHandler} — distinta de
 * {@link IllegalArgumentException} (400, regra de negócio) para não confundir "não autenticado"
 * com "requisição malformada".
 */
public class InvalidCredentialsException extends RuntimeException {

    public InvalidCredentialsException(String message) {
        super(message);
    }
}
