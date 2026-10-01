package br.com.starprotecaoai.starprotecaoapi.shared.exception;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.Ordered;
import org.springframework.stereotype.Component;
import org.springframework.web.servlet.HandlerExceptionResolver;
import org.springframework.web.servlet.ModelAndView;

/**
 * Exceção que chega depois de a resposta já ter sido committed — tipicamente um stream SSE com frames já
 * enviados, re-despachado em ASYNC por um {@code completeWithError}. Nesse ponto não há mais status nem corpo a
 * mudar: qualquer handler do {@link GlobalExceptionHandler} só anexaria um JSON de erro depois dos frames (lixo
 * para o cliente) e o catch-all ainda mandaria "Unhandled exception" ao Sentry.
 *
 * <p>Roda antes do {@code @RestControllerAdvice} e, com a resposta committed, encerra a resolução sem escrever
 * nada (um {@link ModelAndView} vazio = "tratada, sem view"). Com a resposta ainda aberta devolve {@code null}
 * e o fluxo normal segue. Fica logo depois do {@code DefaultErrorAttributes} (que só anota a exceção no request
 * e nunca resolve), para não lhe tirar a anotação.
 *
 * <p>É um resolver, e não uma checagem dentro do {@code GlobalExceptionHandler}, porque lá ela teria de ser
 * repetida em cada {@code @ExceptionHandler} — o {@code IllegalStateException}, por exemplo, vira 409 num
 * handler próprio e escaparia de uma checagem só no catch-all.
 */
@Slf4j
@Component
public class CommittedResponseExceptionResolver implements HandlerExceptionResolver, Ordered {

    @Override
    public ModelAndView resolveException(HttpServletRequest request, HttpServletResponse response,
                                         Object handler, Exception ex) {
        if (!response.isCommitted()) {
            return null;
        }
        log.warn("Exceção depois da resposta já enviada em {} — nada a escrever: {}",
                request.getRequestURI(), ex.toString());
        return new ModelAndView();
    }

    @Override
    public int getOrder() {
        return Ordered.HIGHEST_PRECEDENCE + 1;
    }
}
