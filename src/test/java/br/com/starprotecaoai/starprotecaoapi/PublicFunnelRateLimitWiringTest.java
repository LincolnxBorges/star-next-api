package br.com.starprotecaoai.starprotecaoapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MockMvc;

import java.util.UUID;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.header;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Prova que o {@code PublicRateLimitFilter} está de fato <b>na filter chain</b> e casa com o path que o
 * dispatcher usa.
 *
 * <p>O teste unitário do filtro exercita a lógica com um {@code MockHttpServletRequest} construído à
 * mão; ele não diria nada se o bean não estivesse registrado na chain, ou se o prefixo comparado por
 * {@code startsWith} divergisse do caminho que o Spring realmente roteia. Isso importa aqui porque o
 * filtro é o único freio de um endpoint anônimo que dispara duas APIs pagas por chamada: se ele deixar
 * de ser aplicado, nada quebra — a conta é que sobe.
 */
@Import(TestcontainersConfiguration.class)
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@TestPropertySource(properties = {
        "app.public-funnel.rate-limit.unit-lookup.per-ip=2",
        "app.public-funnel.rate-limit.unit-lookup.per-ip-window=PT10M"
})
class PublicFunnelRateLimitWiringTest {

    @Autowired
    private MockMvc mockMvc;

    private final String path =
            "/api/v1/public/tenants/" + UUID.randomUUID() + "/units/slug/matriz";

    @Test
    void rateLimitFilterIsAppliedToTheRealFunnelRoute() throws Exception {
        // Tenant inexistente → 404 do handler. O que importa é o filtro ter deixado passar e consumido
        // o balde: a resposta vem do controller, não do freio.
        mockMvc.perform(get(path).header("Fly-Client-IP", "203.0.113.77"))
                .andExpect(status().isNotFound());
        mockMvc.perform(get(path).header("Fly-Client-IP", "203.0.113.77"))
                .andExpect(status().isNotFound());

        // Terceira chamada estoura o teto e é barrada ANTES do handler.
        mockMvc.perform(get(path).header("Fly-Client-IP", "203.0.113.77"))
                .andExpect(status().isTooManyRequests())
                .andExpect(header().exists("Retry-After"));
    }

    /**
     * O problema que o endpoint novo resolve era exatamente este: a landing é anônima e o
     * {@code /api/v1/cep} do painel exige role, então o visitante levava <b>401</b>.
     *
     * <p>CEP malformado de propósito — devolve 400 no próprio handler, provando que a requisição
     * atravessou a filter chain sem autenticação e chegou ao controller, <b>sem</b> tocar a ViaCep
     * (um teste não pode depender de rede de terceiro).
     */
    @Test
    void publicCepRouteIsReachableWithoutAuthentication() throws Exception {
        mockMvc.perform(get("/api/v1/public/tenants/" + UUID.randomUUID() + "/cep/123")
                        .header("Fly-Client-IP", "203.0.113.99"))
                .andExpect(status().isBadRequest());
    }

    /** O painel autenticado não pode herdar o freio do funil público. */
    @Test
    void authenticatedRoutesAreUntouchedByTheFilter() throws Exception {
        String panelPath = "/api/v1/tenants/" + UUID.randomUUID() + "/units";
        for (int i = 0; i < 5; i++) {
            // 401 (sem token), nunca 429 — o filtro não se aplica a esta rota.
            mockMvc.perform(get(panelPath).header("Fly-Client-IP", "203.0.113.88"))
                    .andExpect(status().isUnauthorized());
        }
    }
}
