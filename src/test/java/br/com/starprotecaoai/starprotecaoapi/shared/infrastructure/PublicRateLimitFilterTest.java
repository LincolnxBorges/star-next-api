package br.com.starprotecaoai.starprotecaoapi.shared.infrastructure;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.test.util.ReflectionTestUtils;

import java.time.Duration;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.*;

/**
 * Gate G3 da landing pública: o lookup de placa dispara duas APIs pagas por chamada e é anônimo.
 * Cobre o freio, o 429 com {@code Retry-After}, o segundo eixo (por unidade) e — o mais importante —
 * o que o filtro <b>não</b> pode frear: o webhook do WhatsApp e o painel autenticado.
 */
class PublicRateLimitFilterTest {

    private static final String TENANT = UUID.randomUUID().toString();
    private static final String UNIT = UUID.randomUUID().toString();
    private static final String LOOKUP_PATH =
            "/api/v1/public/tenants/" + TENANT + "/units/" + UNIT + "/vehicles/lookup";

    private InMemoryRateLimiter limiter;
    private PublicRateLimitFilter filter;
    private FilterChain chain;

    @BeforeEach
    void setUp() {
        limiter = new InMemoryRateLimiter();
        ReflectionTestUtils.setField(limiter, "maxKeys", 100_000);
        ReflectionTestUtils.setField(limiter, "idleEviction", Duration.ofHours(1));
        // findAndRegisterModules: o corpo do 429 é um ErrorResponse com OffsetDateTime, que um
        // ObjectMapper cru não serializa. Em produção o mapper vem do Boot, já com o módulo JSR-310.
        filter = new PublicRateLimitFilter(limiter, new ObjectMapper().findAndRegisterModules());
        chain = mock(FilterChain.class);
    }

    private MockHttpServletResponse call(String method, String path, String ip) throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest(method, path);
        request.addHeader("Fly-Client-IP", ip);
        MockHttpServletResponse response = new MockHttpServletResponse();
        filter.doFilter(request, response, chain);
        return response;
    }

    @Test
    void vehicleLookup_isThrottledPerIp_and429CarriesRetryAfter() throws Exception {
        // capacity default = 6 por 10min (JÁ dividido por 2: são 2 máquinas em produção)
        for (int i = 0; i < 6; i++) {
            assertThat(call("POST", LOOKUP_PATH, "203.0.113.10").getStatus()).isEqualTo(200);
        }
        MockHttpServletResponse blocked = call("POST", LOOKUP_PATH, "203.0.113.10");

        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isNotNull();
        assertThat(Long.parseLong(blocked.getHeader("Retry-After"))).isPositive();
        assertThat(blocked.getContentAsString()).contains("Muitas tentativas");
        verify(chain, times(6)).doFilter(any(), any());
    }

    /** Baldes são por IP: quem estourou não pode derrubar o visitante seguinte. */
    @Test
    void throttlingOneIpDoesNotBlockAnother() throws Exception {
        for (int i = 0; i < 7; i++) {
            call("POST", LOOKUP_PATH, "203.0.113.10");
        }
        assertThat(call("POST", LOOKUP_PATH, "203.0.113.99").getStatus()).isEqualTo(200);
    }

    /**
     * Segundo eixo: IP distribuído contorna o limite por IP, mas o alvo (a unidade) não muda. Com
     * limite por unidade em 3, o quarto IP distinto já bate no teto da unidade.
     */
    @Test
    void distributedIpsStillHitThePerUnitCeiling() throws Exception {
        ReflectionTestUtils.setField(filter, "vehicleLookupPerUnit", 3);

        assertThat(call("POST", LOOKUP_PATH, "198.51.100.1").getStatus()).isEqualTo(200);
        assertThat(call("POST", LOOKUP_PATH, "198.51.100.2").getStatus()).isEqualTo(200);
        assertThat(call("POST", LOOKUP_PATH, "198.51.100.3").getStatus()).isEqualTo(200);

        MockHttpServletResponse blocked = call("POST", LOOKUP_PATH, "198.51.100.4");
        assertThat(blocked.getStatus()).isEqualTo(429);
    }

    /** Unidades diferentes têm baldes diferentes — raspar o cliente A não fecha o funil do cliente B. */
    @Test
    void perUnitCeilingIsScopedToTheUnit() throws Exception {
        ReflectionTestUtils.setField(filter, "vehicleLookupPerUnit", 2);
        call("POST", LOOKUP_PATH, "198.51.100.1");
        call("POST", LOOKUP_PATH, "198.51.100.2");
        assertThat(call("POST", LOOKUP_PATH, "198.51.100.3").getStatus()).isEqualTo(429);

        String otherUnitPath = "/api/v1/public/tenants/" + TENANT + "/units/"
                + UUID.randomUUID() + "/vehicles/lookup";
        assertThat(call("POST", otherUnitPath, "198.51.100.4").getStatus()).isEqualTo(200);
    }

    // --- Path encodado: o freio tem de enxergar o path como o roteador o enxerga -------------------
    // O Spring roteia com PathPatternParser, que casa contra o segmento DECODIFICADO e sem matrix
    // params. Comparar a URI crua contra literais deixava as duas visões divergirem — e é na fresta
    // que o gate G3 sumia, liberando lookup de placa anônimo e ilimitado (duas APIs pagas por chamada).

    /** {@code looku%70} decodifica para {@code lookup}, roteia para o lookup — e tem de consumir o mesmo balde. */
    @Test
    void percentEncodedSegmentConsumesTheSameBucketAsThePlainForm() throws Exception {
        String encoded = "/api/v1/public/tenants/" + TENANT + "/units/" + UNIT + "/vehicles/looku%70";

        for (int i = 0; i < 3; i++) {
            assertThat(call("POST", LOOKUP_PATH, "203.0.113.80").getStatus()).isEqualTo(200);
        }
        for (int i = 0; i < 3; i++) {
            assertThat(call("POST", encoded, "203.0.113.80").getStatus()).isEqualTo(200);
        }

        // 6 consumidos entre as duas formas: a sétima cai, venha na forma que vier.
        assertThat(call("POST", encoded, "203.0.113.80").getStatus()).isEqualTo(429);
        assertThat(call("POST", LOOKUP_PATH, "203.0.113.80").getStatus()).isEqualTo(429);
        verify(chain, times(6)).doFilter(any(), any());
    }

    /** Matrix param é removido no roteamento; se não for removido aqui também, o balde some. */
    @Test
    void matrixParamDoesNotEscapeTheBrake() throws Exception {
        String withMatrixParam = LOOKUP_PATH + ";x=1";

        for (int i = 0; i < 6; i++) {
            assertThat(call("POST", withMatrixParam, "203.0.113.81").getStatus()).isEqualTo(200);
        }

        assertThat(call("POST", LOOKUP_PATH, "203.0.113.81").getStatus()).isEqualTo(429);
    }

    /**
     * Encoding no próprio prefixo é pior que nas rotas: escapa já no {@code shouldNotFilter} e o
     * filtro nem chega a rodar. Aqui o balde é esgotado <b>só</b> pela forma encodada — a forma crua
     * levar 429 é o que prova que ela entrou no filtro.
     */
    @Test
    void percentEncodedPrefixDoesNotEscapeShouldNotFilter() throws Exception {
        String encodedPrefix =
                "/api/v1/public/tenant%73/" + TENANT + "/units/" + UNIT + "/vehicles/lookup";

        for (int i = 0; i < 6; i++) {
            assertThat(call("POST", encodedPrefix, "203.0.113.82").getStatus()).isEqualTo(200);
        }

        assertThat(call("POST", LOOKUP_PATH, "203.0.113.82").getStatus()).isEqualTo(429);
    }

    /**
     * Eixo por unidade: a chave sai do path. Se ela sair do path <em>cru</em>, cada encoding do slug
     * abre um balde novo e o eixo se fragmenta até virar decoração.
     */
    @Test
    void encodedSlugKeysTheSamePerUnitBucket() throws Exception {
        ReflectionTestUtils.setField(filter, "unitLookupPerUnit", 2);
        String slugPath = "/api/v1/public/tenants/" + TENANT + "/units/slug/matriz";
        String encodedSlugPath = "/api/v1/public/tenants/" + TENANT + "/units/slug/matri%7A";

        // IPs distintos: quem tem de barrar aqui é o eixo da unidade, não o do IP.
        assertThat(call("GET", slugPath, "198.51.100.11").getStatus()).isEqualTo(200);
        assertThat(call("GET", slugPath, "198.51.100.12").getStatus()).isEqualTo(200);

        assertThat(call("GET", encodedSlugPath, "198.51.100.13").getStatus()).isEqualTo(429);
    }

    /** Page load é folgado; o lookup de placa é que sangra. Custos diferentes, limites diferentes. */
    @Test
    void unitLookupIsFarMoreGenerousThanVehicleLookup() throws Exception {
        String slugPath = "/api/v1/public/tenants/" + TENANT + "/units/slug/matriz";
        for (int i = 0; i < 30; i++) {
            assertThat(call("GET", slugPath, "203.0.113.20").getStatus()).isEqualTo(200);
        }
        assertThat(call("GET", slugPath, "203.0.113.20").getStatus()).isEqualTo(429);
    }

    /**
     * O webhook e o exchange de Flows são chamados pela Meta, de poucos IPs, em volume legítimo e com
     * retry. Um 429 ali derruba mensagem de cliente — por isso o filtro cobre
     * {@code /api/v1/public/tenants/}, não {@code /api/v1/public/}.
     */
    @Test
    void whatsappWebhookIsNeverThrottled() throws Exception {
        for (int i = 0; i < 200; i++) {
            MockHttpServletResponse response =
                    call("POST", "/api/v1/public/whatsapp/webhook", "203.0.113.30");
            assertThat(response.getStatus()).isEqualTo(200);
        }
        verify(chain, times(200)).doFilter(any(), any());
    }

    /** O painel autenticado não é do escopo deste filtro. */
    @Test
    void authenticatedPanelIsNeverThrottled() throws Exception {
        String panelPath = "/api/v1/tenants/" + TENANT + "/units/" + UNIT + "/quotations";
        for (int i = 0; i < 100; i++) {
            assertThat(call("POST", panelPath, "203.0.113.40").getStatus()).isEqualTo(200);
        }
    }

    /**
     * O CEP nasceu sob {@code /tenants/} justamente para cair aqui: ele dispara uma chamada externa
     * por requisição, e fora do prefixo nasceria sem freio. Mas estar sob o prefixo não basta — o
     * {@code classify} precisa conhecer a forma {@code {tenantId}/cep/{cep}}, que tem 3 segmentos e
     * não casa com o {@code units/} das outras três rotas. Este teste é o que prova que conhece.
     */
    @Test
    void cepLookupIsThrottledOnItsOwnBucket() throws Exception {
        String cepPath = "/api/v1/public/tenants/" + TENANT + "/cep/18000000";

        for (int i = 0; i < 20; i++) {
            assertThat(call("GET", cepPath, "203.0.113.70").getStatus()).isEqualTo(200);
        }

        MockHttpServletResponse blocked = call("GET", cepPath, "203.0.113.70");
        assertThat(blocked.getStatus()).isEqualTo(429);
        assertThat(blocked.getHeader("Retry-After")).isNotNull();
    }

    /** Balde próprio: esgotar o CEP não pode fechar o lookup de placa do mesmo visitante. */
    @Test
    void cepBucketIsSeparateFromVehicleLookup() throws Exception {
        String cepPath = "/api/v1/public/tenants/" + TENANT + "/cep/18000000";
        for (int i = 0; i < 25; i++) {
            call("GET", cepPath, "203.0.113.71");
        }

        assertThat(call("POST", LOOKUP_PATH, "203.0.113.71").getStatus()).isEqualTo(200);
    }

    /**
     * Sem segundo eixo, de propósito: o análogo seria um balde por tenant, mas o endpoint não valida
     * o {@code tenantId} — bastaria variar o UUID para escapar. Um eixo que o atacante escolhe não é
     * um eixo, e fingir que é seria pior que não ter.
     */
    @Test
    void cepHasNoSecondAxis_soTrocarDeTenantNaoLibera() throws Exception {
        for (int i = 0; i < 21; i++) {
            call("GET", "/api/v1/public/tenants/" + TENANT + "/cep/18000000", "203.0.113.72");
        }

        // Mesmo IP, tenant diferente: continua barrado, porque o balde que conta é o do IP.
        MockHttpServletResponse other =
                call("GET", "/api/v1/public/tenants/" + UUID.randomUUID() + "/cep/18000000", "203.0.113.72");
        assertThat(other.getStatus()).isEqualTo(429);
    }

    /** Rota inexistente sob o prefixo do funil não é trabalho do filtro — segue e o Spring dá 404. */
    @Test
    void unknownPathUnderFunnelPrefixPassesThrough() throws Exception {
        for (int i = 0; i < 50; i++) {
            assertThat(call("GET", "/api/v1/public/tenants/" + TENANT + "/units", "203.0.113.50")
                    .getStatus()).isEqualTo(200);
        }
    }

    @Test
    void disabledFilterLetsEverythingThrough() throws Exception {
        ReflectionTestUtils.setField(filter, "enabled", false);
        for (int i = 0; i < 50; i++) {
            assertThat(call("POST", LOOKUP_PATH, "203.0.113.60").getStatus()).isEqualTo(200);
        }
    }
}
