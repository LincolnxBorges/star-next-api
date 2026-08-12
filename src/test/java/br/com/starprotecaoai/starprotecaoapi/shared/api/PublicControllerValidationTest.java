package br.com.starprotecaoai.starprotecaoapi.shared.api;

import br.com.starprotecaoai.starprotecaoapi.customer.infrastructure.CepLookupService;
import br.com.starprotecaoai.starprotecaoapi.shared.application.service.PublicQuotationService;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.UUID;
import java.util.function.Consumer;

import static org.hamcrest.Matchers.containsString;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * O ponto desta suíte não é o 400 — é <b>onde</b> ele acontece.
 *
 * <p>O funil é anônimo e o {@code createQuotation} chama o {@code VehicleLookupService} logo na
 * entrada, queimando <b>duas APIs pagas por chamada</b> (PowerCRM + WDAPI FIPE). Enquanto os campos de
 * texto livre não tinham teto, um payload de 1 MB atravessava o {@code @Valid}, gastava as duas APIs e
 * só estourava depois, no insert, como 409 — barato para o atacante (consome um balde só do freio) e
 * ilegível para o visitante. {@link RequestValidationTest} prova que a constraint existe; aqui se prova
 * que ela corta <b>antes</b> do service, que é o que evita a chamada paga.
 *
 * <p>Standalone setup em vez de {@code @WebMvcTest}: o que está sob teste é o par
 * {@code @Valid} + {@code GlobalExceptionHandler}, não o wiring de segurança — e este repositório não
 * usa {@code @WebMvcTest} em lugar nenhum.
 */
@ExtendWith(MockitoExtension.class)
class PublicControllerValidationTest {

    private static final String PATH = "/api/v1/public/tenants/" + UUID.randomUUID()
            + "/units/" + UUID.randomUUID() + "/quotations";

    @Mock private PublicQuotationService publicQuotationService;
    @Mock private CepLookupService cepLookupService;

    private MockMvc mockMvc;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PublicController(publicQuotationService, cepLookupService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    @Test
    void oversizedTextField_isRejectedBeforeThePaidLookup() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> body.put("customerName", "x".repeat(1_000)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("customerName")));

        // O ponto todo da correção: nenhuma API paga foi tocada.
        verifyNoInteractions(publicQuotationService);
    }

    /** {@code city} vem de {@code customer_addresses} (100), não de {@code leads} (255). */
    @Test
    void addressFieldOverTheTighterLimit_isRejectedBeforeThePaidLookup() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> body.put("city", "x".repeat(101)))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("city")));

        verifyNoInteractions(publicQuotationService);
    }

    /** UF com 3 letras: antes 409 "restrição violada", agora 400 dizendo o campo. */
    @Test
    void threeLetterState_is400WithTheFieldName_notA409() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> body.put("state", "SPO"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.status").value(400))
                .andExpect(jsonPath("$.message").value(containsString("state")));

        verifyNoInteractions(publicQuotationService);
    }

    /**
     * O caso economicamente mais relevante da correção de formato. Antes, uma placa malformada
     * atravessava o {@code @Valid}, o funil a mandava assim mesmo ao {@code VehicleLookupService} e
     * <b>gastava as duas APIs pagas</b> para receber um "não encontrado" que o regex responde de graça.
     * A landing já barrava isso no zod — mas um chamador direto não executa JavaScript.
     */
    @Test
    void malformedPlate_isRejectedBeforeThePaidLookup() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> body.put("plate", "XX"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("plate")));

        verifyNoInteractions(publicQuotationService);
    }

    /** UF que não existe: o servidor é mais estrito que a landing, que só confere o tamanho 2. */
    @Test
    void nonExistentState_isRejectedBeforeThePaidLookup() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> body.put("state", "XX"))))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(containsString("state")));

        verifyNoInteractions(publicQuotationService);
    }

    /**
     * Contraprova: sem ela os testes acima passariam mesmo que o payload estivesse sendo recusado por
     * outro motivo qualquer, e o corte "antes do service" não provaria nada.
     */
    @Test
    void validPayloadStillReachesTheService() throws Exception {
        mockMvc.perform(post(PATH)
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(payload(body -> {})))
                .andExpect(status().isCreated());

        verify(publicQuotationService).createQuotation(any(UUID.class), any(UUID.class), any());
    }

    /** Payload válido do funil, com o campo em teste sobrescrito. */
    private String payload(Consumer<Map<String, Object>> customizer) throws Exception {
        Map<String, Object> body = new LinkedHashMap<>();
        body.put("customerName", "Maria Souza");
        body.put("customerEmail", "maria@exemplo.com");
        body.put("customerPhone", "15999998888");
        body.put("cep", "18000-000");
        body.put("street", "Rua das Palmeiras");
        body.put("number", "1234");
        body.put("complement", "Apto 12");
        body.put("neighborhood", "Centro");
        body.put("city", "Sorocaba");
        body.put("state", "SP");
        body.put("plate", "ABC1D34");
        body.put("usageType", "PARTICULAR");
        customizer.accept(body);
        return objectMapper.writeValueAsString(body);
    }
}
