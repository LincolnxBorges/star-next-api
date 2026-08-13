package br.com.starprotecaoai.starprotecaoapi.shared.exception;

import br.com.starprotecaoai.starprotecaoapi.shared.dto.ErrorResponse;
import jakarta.persistence.EntityNotFoundException;
import jakarta.validation.ConstraintViolationException;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.dao.EmptyResultDataAccessException;
import org.springframework.dao.IncorrectResultSizeDataAccessException;
import org.springframework.dao.OptimisticLockingFailureException;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.multipart.MaxUploadSizeExceededException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import lombok.extern.slf4j.Slf4j;

import java.time.DateTimeException;
import java.util.stream.Collectors;

@Slf4j
@RestControllerAdvice
public class GlobalExceptionHandler {

    @ExceptionHandler(EntityNotFoundException.class)
    public ResponseEntity<ErrorResponse> handleNotFound(EntityNotFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(404, "Not Found", ex.getMessage()));
    }

    @ExceptionHandler(IllegalArgumentException.class)
    public ResponseEntity<ErrorResponse> handleBadRequest(IllegalArgumentException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Bad Request", ex.getMessage()));
    }

    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ErrorResponse> handleConflictState(IllegalStateException ex) {
        // Regra de negócio de estado conflitante (ex.: contrato já existe para a cotação,
        // integração já configurada). Logamos em WARN para não sumir com o sinal, mas não é um 500.
        log.warn("Illegal state: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(409, "Conflict", ex.getMessage()));
    }

    @ExceptionHandler(InvalidCredentialsException.class)
    public ResponseEntity<ErrorResponse> handleInvalidCredentials(InvalidCredentialsException ex) {
        // Falha de autenticação (login/refresh) → 401, não 400.
        return ResponseEntity.status(HttpStatus.UNAUTHORIZED)
                .body(ErrorResponse.of(401, "Unauthorized", ex.getMessage()));
    }

    @ExceptionHandler(AccessDeniedException.class)
    public ResponseEntity<ErrorResponse> handleAccessDenied(AccessDeniedException ex) {
        return ResponseEntity.status(HttpStatus.FORBIDDEN)
                .body(ErrorResponse.of(403, "Forbidden", "Access denied"));
    }

    @ExceptionHandler(ExternalApiException.class)
    public ResponseEntity<ErrorResponse> handleExternalApi(ExternalApiException ex) {
        return ResponseEntity.status(HttpStatus.BAD_GATEWAY)
                .body(ErrorResponse.of(502, "Bad Gateway", ex.getMessage()));
    }

    @ExceptionHandler(OptimisticLockingFailureException.class)
    public ResponseEntity<ErrorResponse> handleOptimisticLock(OptimisticLockingFailureException ex) {
        // Duas atualizações concorrentes da mesma linha (@Version) — a segunda perde a corrida.
        log.warn("Optimistic lock conflict: {}", ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(409, "Conflict", "Registro modificado concorrentemente; recarregue e tente novamente"));
    }

    @ExceptionHandler(DataIntegrityViolationException.class)
    public ResponseEntity<ErrorResponse> handleConflict(DataIntegrityViolationException ex) {
        log.warn("Data integrity violation: {}", ex.getMostSpecificCause().getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(409, "Conflict", "Registro já existe ou restrição violada"));
    }

    /**
     * Consulta que deveria devolver no máximo uma linha devolveu várias — é invariante de unicidade
     * violado no banco, não erro do cliente. Sem este handler a exceção caía no catch-all e virava um
     * 500 mudo: foi exatamente o que escondeu o bug de escopo do funil público, em que
     * {@code findBySlugAndActive} buscava um slug único-por-tenant sem o tenant e casava duas
     * unidades de clientes diferentes.
     *
     * <p>409 pelo mesmo motivo de {@link #handleConflict(DataIntegrityViolationException)}: é o par de
     * leitura da mesma classe de problema. WARN para o sinal não sumir; mensagem genérica para não
     * vazar qual registro duplicou.
     */
    @ExceptionHandler(IncorrectResultSizeDataAccessException.class)
    public ResponseEntity<ErrorResponse> handleIncorrectResultSize(IncorrectResultSizeDataAccessException ex) {
        log.warn("Query de resultado único retornou {} linhas (esperado {}): {}",
                ex.getActualSize(), ex.getExpectedSize(), ex.getMessage());
        return ResponseEntity.status(HttpStatus.CONFLICT)
                .body(ErrorResponse.of(409, "Conflict", "Registro ambíguo; contate o suporte"));
    }

    /**
     * Subclasse de {@link IncorrectResultSizeDataAccessException} com significado oposto — esperava
     * uma linha e não veio nenhuma. É ausência, não ambiguidade: 404, alinhado a
     * {@link #handleNotFound(EntityNotFoundException)}. Declarado à parte porque o Spring resolve pelo
     * tipo mais específico; sem ele, um "não encontrado" sairia como 409.
     */
    @ExceptionHandler(EmptyResultDataAccessException.class)
    public ResponseEntity<ErrorResponse> handleEmptyResult(EmptyResultDataAccessException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(404, "Not Found", "Registro não encontrado"));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ErrorResponse> handleValidation(MethodArgumentNotValidException ex) {
        String message = ex.getBindingResult().getFieldErrors().stream()
                .map(e -> e.getField() + ": " + e.getDefaultMessage())
                .collect(Collectors.joining(", "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Validation Error", message));
    }

    @ExceptionHandler(ConstraintViolationException.class)
    public ResponseEntity<ErrorResponse> handleConstraintViolation(ConstraintViolationException ex) {
        String message = ex.getConstraintViolations().stream()
                .map(v -> v.getPropertyPath() + ": " + v.getMessage())
                .collect(Collectors.joining(", "));
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Validation Error", message));
    }

    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ErrorResponse> handleUnreadableBody(HttpMessageNotReadableException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Bad Request", "Corpo da requisição inválido ou malformado"));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ErrorResponse> handleTypeMismatch(MethodArgumentTypeMismatchException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Bad Request", "Parâmetro '" + ex.getName() + "' com valor inválido"));
    }

    @ExceptionHandler(DateTimeException.class)
    public ResponseEntity<ErrorResponse> handleDateTime(DateTimeException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Bad Request", "Data/hora inválida"));
    }

    @ExceptionHandler(MaxUploadSizeExceededException.class)
    public ResponseEntity<ErrorResponse> handleMaxUploadSize(MaxUploadSizeExceededException ex) {
        return ResponseEntity.status(HttpStatus.BAD_REQUEST)
                .body(ErrorResponse.of(400, "Bad Request", "Arquivo excede o tamanho máximo de 10MB"));
    }

    /**
     * Rota que não existe — 404, mas com mensagem nossa.
     *
     * <p>O {@code detail} que o Spring produz aqui é {@code "No static resource {path}."}: vocabulário
     * do despachante de arquivos estáticos, que é por onde a requisição sem handler termina caindo. Numa
     * API JSON isso não descreve nada — pior, o funil público mostra esta mensagem para o <b>visitante</b>
     * da landing, que leria "static resource" sobre uma cotação. Por isso a mensagem é genérica, no mesmo
     * tom de {@link #handleEmptyResult}. O status continua vindo do framework.
     *
     * <p>É o único da família {@code ErrorResponse} do Spring que ganha handler próprio: os outros
     * ({@code 405}, {@code 415}) já descrevem a si mesmos bem — "Method 'POST' is not supported." — e
     * seguem pelo caminho genérico de {@link #handleGeneric}.
     */
    @ExceptionHandler(NoResourceFoundException.class)
    public ResponseEntity<ErrorResponse> handleNoResourceFound(NoResourceFoundException ex) {
        return ResponseEntity.status(HttpStatus.NOT_FOUND)
                .body(ErrorResponse.of(404, "Not Found", "Recurso não encontrado"));
    }

    /**
     * Preserva o status de {@link ErrorResponseException} — a que o <b>nosso</b> código lança.
     *
     * <p>⚠️ Ela <b>não</b> cobre as exceções que o próprio Spring MVC lança: ver
     * {@link #handleGeneric}.
     */
    @ExceptionHandler(ErrorResponseException.class)
    public ResponseEntity<ErrorResponse> handleErrorResponse(ErrorResponseException ex) {
        return fromErrorResponse(ex);
    }

    /**
     * Último recurso — e o lugar onde as exceções de MVC do Spring são resgatadas antes de virarem 500.
     *
     * <h2>Por que o teste aqui, e não um {@code @ExceptionHandler} por exceção</h2>
     * {@link NoResourceFoundException} (404), {@code HttpRequestMethodNotSupportedException} (405),
     * {@code HttpMediaTypeNotSupportedException} (415) e companhia <b>implementam</b>
     * {@code org.springframework.web.ErrorResponse} mas <b>não estendem</b>
     * {@link ErrorResponseException}: são irmãs, não subclasses. Declarar um handler para a interface é
     * impossível — {@code @ExceptionHandler} só aceita tipos {@code Throwable} —, e enumerar as
     * subclasses uma a uma deixaria de fora as que o Spring adicionar depois. Por isso a checagem
     * acontece na porta do catch-all, valendo para a família inteira.
     *
     * <p>Sem isso, <b>toda</b> a API devolvia 500 para rota inexistente e método não suportado, e cada
     * 404 entrava no Sentry como erro de servidor. O status errado não ficava só no funil público: é o
     * comportamento de qualquer endpoint.
     */
    @ExceptionHandler(Exception.class)
    public ResponseEntity<ErrorResponse> handleGeneric(Exception ex) {
        if (ex instanceof org.springframework.web.ErrorResponse springError) {
            // 4xx do próprio framework não é falha do servidor: nada de log.error, senão o Sentry
            // recebe cada 404 de scanner de porta como incidente.
            return fromErrorResponse(springError);
        }
        log.error("Unhandled exception", ex);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(ErrorResponse.of(500, "Internal Server Error", "An unexpected error occurred"));
    }

    /**
     * Traduz o contrato de erro do Spring para o {@link ErrorResponse} da casa — o corpo que os
     * clientes desta API já esperam. O parâmetro é qualificado por extenso porque a interface do Spring
     * e o nosso DTO têm o mesmo nome simples.
     *
     * <p><b>Os headers vêm junto, e não é detalhe.</b> Parte do significado destes erros viaja em header,
     * não no corpo: o {@code Allow} de um 405 é o que diz <em>quais</em> métodos servem, e a RFC 9110
     * exige que ele acompanhe a resposta; o 415 leva {@code Accept} pelo mesmo motivo. Cada exceção já
     * monta os seus em {@code getHeaders()} — descartá-los devolvia um 405 que só sabe dizer "não", sem
     * dizer o quê.
     */
    private static ResponseEntity<ErrorResponse> fromErrorResponse(
            org.springframework.web.ErrorResponse springError) {
        HttpStatusCode status = springError.getStatusCode();
        HttpStatus resolved = HttpStatus.resolve(status.value());
        String error = resolved != null ? resolved.getReasonPhrase() : "Error";
        String detail = springError.getBody() != null && springError.getBody().getDetail() != null
                ? springError.getBody().getDetail() : error;
        return ResponseEntity.status(status)
                .headers(springError.getHeaders())
                .body(ErrorResponse.of(status.value(), error, detail));
    }
}
