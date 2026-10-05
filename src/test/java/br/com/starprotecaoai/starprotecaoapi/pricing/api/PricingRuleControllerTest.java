package br.com.starprotecaoai.starprotecaoapi.pricing.api;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.PricingRuleResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.PricingRuleService;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Standalone setup + {@code GlobalExceptionHandler}, como o {@code TenantWhatsAppTemplateControllerTest}:
 * cobre a Bean Validation do corpo de criação da regra de preço.
 */
@ExtendWith(MockitoExtension.class)
class PricingRuleControllerTest {

    @Mock private PricingRuleService pricingRuleService;
    @Mock private TenantAccessValidator tenantAccessValidator;

    private MockMvc mockMvc;
    private final String basePath = "/api/v1/tenants/" + UUID.randomUUID()
            + "/units/" + UUID.randomUUID() + "/pricing-rules";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new PricingRuleController(pricingRuleService, tenantAccessValidator))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static String corpo(String participationQuota) {
        return """
                {"category":"NORMAL","rangeMin":0,"rangeMax":50000,"monthlyFee":190.00,"participationQuota":%s}
                """.formatted(participationQuota);
    }

    @Test
    void criarComParticipacaoNegativaRetorna400() throws Exception {
        mockMvc.perform(post(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("-1")))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(pricingRuleService);
    }

    @Test
    void criarSemParticipacaoRetorna201() throws Exception {
        when(pricingRuleService.create(any(), any(), any())).thenReturn(new PricingRuleResponse(
                UUID.randomUUID(), VehicleCategory.NORMAL, BigDecimal.ZERO, new BigDecimal("50000"),
                new BigDecimal("190.00"), null, true, OffsetDateTime.now()));

        mockMvc.perform(post(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("null")))
                .andExpect(status().isCreated());
    }
}
