package br.com.starprotecaoai.starprotecaoapi.pricing.api;

import br.com.starprotecaoai.starprotecaoapi.pricing.application.dto.TenantPricingSettingsResponse;
import br.com.starprotecaoai.starprotecaoapi.pricing.application.service.TenantPricingSettingsService;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Standalone setup + {@code GlobalExceptionHandler}, como o {@code TenantWhatsAppTemplateControllerTest}:
 * {@code @PreAuthorize} não roda aqui, então o RBAC é verificado <b>sobre a anotação</b>.
 */
@ExtendWith(MockitoExtension.class)
class TenantPricingSettingsControllerTest {

    @Mock private TenantPricingSettingsService settingsService;
    @Mock private TenantAccessValidator tenantAccessValidator;

    private MockMvc mockMvc;
    private final String basePath = "/api/v1/tenants/" + UUID.randomUUID() + "/pricing-settings";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new TenantPricingSettingsController(settingsService, tenantAccessValidator))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static TenantPricingSettingsResponse resposta() {
        return new TenantPricingSettingsResponse(new BigDecimal("3.00"), new BigDecimal("15.00"), true,
                OffsetDateTime.now());
    }

    private static String corpo(String rate, String discount) {
        return """
                {"participationRate":%s,"adhesionDiscount":%s}
                """.formatted(rate, discount);
    }

    @Test
    void consultarRetorna200() throws Exception {
        when(settingsService.get(any())).thenReturn(TenantPricingSettingsResponse.defaults());

        mockMvc.perform(get(basePath))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.participationRate").value(2.00))
                .andExpect(jsonPath("$.adhesionDiscount").value(0.00))
                .andExpect(jsonPath("$.customized").value(false));
    }

    @Test
    void definirRetorna200() throws Exception {
        when(settingsService.upsert(any(), any())).thenReturn(resposta());

        mockMvc.perform(put(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("3.00", "15.00")))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.customized").value(true));
    }

    @Test
    void descontoDeCemPorCentoEAceito() throws Exception {
        when(settingsService.upsert(any(), any())).thenReturn(resposta());

        mockMvc.perform(put(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("2", "100")))
                .andExpect(status().isOk());
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "{\"participationRate\":-1,\"adhesionDiscount\":20}",
            "{\"participationRate\":100.01,\"adhesionDiscount\":20}",
            "{\"participationRate\":2.005,\"adhesionDiscount\":20}",
            "{\"participationRate\":2,\"adhesionDiscount\":-0.01}",
            "{\"participationRate\":2,\"adhesionDiscount\":101}",
            "{\"adhesionDiscount\":20}",
            "{\"participationRate\":2}"
    })
    void corpoInvalidoRetorna400ENaoChegaAoService(String corpo) throws Exception {
        mockMvc.perform(put(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(settingsService);
    }

    /** Tenant divergente do JWT (ou MANAGER/SELLER) nunca chega ao service. */
    @Test
    void acessoNegadoRetorna403ENaoChegaAoService() throws Exception {
        doThrow(new AccessDeniedException("Tenant-wide access denied"))
                .when(tenantAccessValidator).validateTenantWideAccess(any());

        mockMvc.perform(get(basePath)).andExpect(status().isForbidden());
        mockMvc.perform(put(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("3", "15")))
                .andExpect(status().isForbidden());

        verifyNoInteractions(settingsService);
    }

    @Test
    void todoHandlerValidaOAcessoTenantWide() throws Exception {
        when(settingsService.get(any())).thenReturn(TenantPricingSettingsResponse.defaults());
        when(settingsService.upsert(any(), any())).thenReturn(resposta());

        mockMvc.perform(get(basePath));
        mockMvc.perform(put(basePath).contentType(MediaType.APPLICATION_JSON).content(corpo("3", "15")));

        verify(tenantAccessValidator, times(2)).validateTenantWideAccess(any());
    }

    /** Preço da operadora inteira: MANAGER e SELLER não entram. */
    @Test
    void todoHandlerExigeOwnerOuAdmin() {
        Method[] handlers = Arrays.stream(TenantPricingSettingsController.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .filter(m -> !m.isSynthetic())
                .toArray(Method[]::new);

        assertThat(handlers).hasSize(2);
        for (Method method : handlers) {
            PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
            assertThat(preAuthorize).as("endpoint %s sem @PreAuthorize", method.getName()).isNotNull();
            assertThat(preAuthorize.value()).isEqualTo("hasAnyRole('OWNER', 'ADMIN')");
        }
    }
}
