package br.com.starprotecaoai.starprotecaoapi.shared.exception;

import jakarta.validation.ConstraintViolationException;
import org.junit.jupiter.api.Test;
import org.springframework.http.HttpStatus;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.web.ErrorResponseException;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

import java.time.DateTimeException;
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
}
