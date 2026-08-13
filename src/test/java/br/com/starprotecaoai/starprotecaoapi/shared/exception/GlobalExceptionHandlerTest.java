package br.com.starprotecaoai.starprotecaoapi.shared.exception;

import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpMethod;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.HttpMediaTypeNotSupportedException;
import org.springframework.web.HttpRequestMethodNotSupportedException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;
import org.springframework.web.servlet.resource.NoResourceFoundException;

import java.time.DateTimeException;
import java.util.List;
import java.util.Set;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Cobre o Fix #5: exceções que antes caíam no catch-all Exception → 500 agora recebem o status correto,
 * e as exceções web do Spring (4xx) não são mais rebaixadas.
 */
class GlobalExceptionHandlerTest {

    private final GlobalExceptionHandler handler = new GlobalExceptionHandler();

    @Test
    void illegalState_maps_to_409() {
        var resp = handler.handleConflictState(new IllegalStateException("Contract already exists"));
        assertThat(resp.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void optimisticLock_maps_to_409() {
        var resp = handler.handleOptimisticLock(
                new org.springframework.dao.OptimisticLockingFailureException("row changed"));
        assertThat(resp.getStatusCode().value()).isEqualTo(409);
    }

    @Test
    void malformedBody_maps_to_400() {
        var resp = handler.handleUnreadableBody(
                new HttpMessageNotReadableException("bad json", (org.springframework.http.HttpInputMessage) null));
        assertThat(resp.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void typeMismatch_maps_to_400() {
        var ex = new MethodArgumentTypeMismatchException("nope", UUID.class, "tenantId", null, new Exception());
        var resp = handler.handleTypeMismatch(ex);
        assertThat(resp.getStatusCode().value()).isEqualTo(400);
        assertThat(resp.getBody().message()).contains("tenantId");
    }

    @Test
    void constraintViolation_maps_to_400() {
        var resp = handler.handleConstraintViolation(new ConstraintViolationException("invalid", Set.of()));
        assertThat(resp.getStatusCode().value()).isEqualTo(400);
    }

    @Test
    void dateTime_maps_to_400() {
        var resp = handler.handleDateTime(new DateTimeException("Invalid value for MonthOfYear"));
        assertThat(resp.getStatusCode().value()).isEqualTo(400);
    }

    /**
     * Gate G2 da landing pública: a ausência deste handler transformava o cruzamento de tenant do
     * lookup por slug num 500 mudo.
     */
    @Test
    void incorrectResultSize_maps_to_409_notSilent500() {
        var resp = handler.handleIncorrectResultSize(
                new org.springframework.dao.IncorrectResultSizeDataAccessException(1, 2));
        assertThat(resp.getStatusCode().value()).isEqualTo(409);
        assertThat(resp.getBody().message()).doesNotContain("slug");
    }

    /** Subclasse com significado oposto (esperava 1, veio 0) — ausência é 404, não conflito. */
    @Test
    void emptyResult_maps_to_404_notConflict() {
        var resp = handler.handleEmptyResult(
                new org.springframework.dao.EmptyResultDataAccessException(1));
        assertThat(resp.getStatusCode().value()).isEqualTo(404);
    }

    @Test
    void frameworkWebException_preservesStatus_notDowngradedTo500() {
        var resp = handler.handleErrorResponse(new ErrorResponseException(HttpStatus.METHOD_NOT_ALLOWED));
        assertThat(resp.getStatusCode().value()).isEqualTo(405);
    }

    // --- As exceções que o Spring REALMENTE lança ------------------------------------------------
    // O teste acima constrói um ErrorResponseException à mão — que o Spring nunca lança para um 405 —
    // e por isso passava mesmo com o bug de pé. As de verdade implementam a interface ErrorResponse
    // sem estender ErrorResponseException, caíam no catch-all e viravam 500 na API inteira.

    /** `POST` num endpoint que só aceita `GET`. Antes: 500. */
    @Test
    void methodNotSupported_maps_to_405_notTo500() {
        var resp = handler.handleGeneric(new HttpRequestMethodNotSupportedException("POST"));

        assertThat(resp.getStatusCode().value()).isEqualTo(405);
        assertThat(resp.getBody().error()).isEqualTo("Method Not Allowed");
    }

    /**
     * Metade do significado de um 405 está no header: sem {@code Allow}, a resposta diz que o método não
     * serve mas não diz qual serve — e a RFC 9110 exige o header. Quem monta a lista é a própria exceção,
     * em {@code getHeaders()}; o teste existe para garantir que ela não é descartada na tradução para o
     * nosso {@code ErrorResponse}.
     */
    @Test
    void methodNotSupported_carriesAllowHeader() {
        var resp = handler.handleGeneric(
                new HttpRequestMethodNotSupportedException("POST", List.of("GET", "PATCH")));

        assertThat(resp.getHeaders().getAllow()).containsExactlyInAnyOrder(HttpMethod.GET, HttpMethod.PATCH);
    }

    /** Rota que não existe. Antes: 500 — e cada 404 de scanner virava incidente no Sentry. */
    @Test
    void unknownRoute_maps_to_404_notTo500() {
        var resp = handler.handleNoResourceFound(new NoResourceFoundException(
                HttpMethod.GET, "api/v1/public/units/slug/matriz", "/api/v1/public/units/slug/matriz"));

        assertThat(resp.getStatusCode().value()).isEqualTo(404);
        assertThat(resp.getBody().error()).isEqualTo("Not Found");
    }

    /**
     * O detail do Spring para rota inexistente é {@code "No static resource {path}."} — vocabulário de
     * arquivo estático numa API JSON, e o visitante da landing pública lê essa mensagem. Trocada por uma
     * genérica; o teste trava o vazamento do jargão e do path de volta na resposta.
     */
    @Test
    void unknownRoute_doesNotLeakStaticResourceWording() {
        var resp = handler.handleNoResourceFound(new NoResourceFoundException(
                HttpMethod.GET, "api/v1/public/units/slug/matriz", "/api/v1/public/units/slug/matriz"));

        assertThat(resp.getBody().message()).isEqualTo("Recurso não encontrado");
        assertThat(resp.getBody().message()).doesNotContain("static resource", "api/v1");
    }

    /** Content-Type que o endpoint não aceita. Mesma família, mesmo caminho. */
    @Test
    void unsupportedMediaType_maps_to_415_notTo500() {
        var resp = handler.handleGeneric(
                new HttpMediaTypeNotSupportedException(MediaType.TEXT_PLAIN, List.of(MediaType.APPLICATION_JSON)));

        assertThat(resp.getStatusCode().value()).isEqualTo(415);
        // Mesmo raciocínio do Allow: o 415 diz o que aceita pelo header Accept.
        assertThat(resp.getHeaders().getAccept()).containsExactly(MediaType.APPLICATION_JSON);
    }

    /** O catch-all continua sendo catch-all: o que não é 4xx do framework segue como 500. */
    @Test
    void genuineFailure_stillMapsTo500() {
        var resp = handler.handleGeneric(new RuntimeException("conexão caiu"));

        assertThat(resp.getStatusCode().value()).isEqualTo(500);
        assertThat(resp.getBody().message()).isEqualTo("An unexpected error occurred");
    }
}
