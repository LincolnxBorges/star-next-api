package br.com.starprotecaoai.starprotecaoapi.shared.exception;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.servlet.ModelAndView;

import static org.assertj.core.api.Assertions.assertThat;

class CommittedResponseExceptionResolverTest {

    private final CommittedResponseExceptionResolver resolver = new CommittedResponseExceptionResolver();

    @Test
    void respostaAbertaSegueParaOFluxoNormal() {
        // null = "não resolvi": o GlobalExceptionHandler continua decidindo status e corpo.
        ModelAndView mav = resolver.resolveException(
                new MockHttpServletRequest(), new MockHttpServletResponse(), null, new IllegalStateException("x"));

        assertThat(mav).isNull();
    }

    @Test
    void respostaCommittedEncerraSemEscreverNada() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        response.setCommitted(true);

        ModelAndView mav = resolver.resolveException(
                new MockHttpServletRequest(), response, null, new IllegalStateException("stream abortado"));

        assertThat(mav).isNotNull();
        assertThat(mav.isEmpty()).isTrue(); // tratada, sem view
        assertThat(response.getContentLength()).isZero();
    }
}
