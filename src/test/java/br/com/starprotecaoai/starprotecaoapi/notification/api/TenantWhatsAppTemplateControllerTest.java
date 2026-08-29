package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.ApprovedWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.TenantWhatsAppTemplateService;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.MediaType;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.lang.reflect.Modifier;
import java.time.OffsetDateTime;
import java.util.Arrays;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.delete;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Standalone setup + {@code GlobalExceptionHandler}, como o {@code NotificationControllerTest}: este
 * repositório não usa {@code @WebMvcTest} em lugar nenhum, e por isso {@code @PreAuthorize} não roda
 * aqui — o teste de RBAC é feito <b>sobre a anotação</b>, que é onde a regressão aconteceria.
 */
@ExtendWith(MockitoExtension.class)
class TenantWhatsAppTemplateControllerTest {

    @Mock private TenantWhatsAppTemplateService templateService;
    @Mock private TenantAccessValidator tenantAccessValidator;

    private MockMvc mockMvc;
    private final ObjectMapper mapper = new ObjectMapper();
    private final String basePath = "/api/v1/tenants/" + UUID.randomUUID() + "/whatsapp/templates";

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new TenantWhatsAppTemplateController(templateService, tenantAccessValidator))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static TenantWhatsAppTemplateResponse resposta() {
        return new TenantWhatsAppTemplateResponse(UUID.randomUUID(), NotificationType.SINISTRO_STATUS,
                "aviso_sinistro", "pt_BR", true, OffsetDateTime.now(), OffsetDateTime.now());
    }

    private String corpo(String nome, String idioma, Boolean ativo) throws Exception {
        return mapper.writeValueAsString(new TenantWhatsAppTemplateRequest(nome, idioma, ativo));
    }

    @Test
    void listarRetorna200EDelegaAoService() throws Exception {
        when(templateService.list(any())).thenReturn(List.of(resposta()));

        mockMvc.perform(get(basePath))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].templateName").value("aviso_sinistro"))
                .andExpect(jsonPath("$[0].notificationType").value("SINISTRO_STATUS"));
    }

    @Test
    void listarDisponiveisDevolveOVereditoDeCadaTemplate() throws Exception {
        when(templateService.listAvailable(any())).thenReturn(List.of(
                new ApprovedWhatsAppTemplateResponse("aviso_sinistro", "pt_BR", "APPROVED", "UTILITY",
                        2, true, null, null),
                new ApprovedWhatsAppTemplateResponse("promo", "pt_BR", "PENDING", "MARKETING",
                        2, false, "Template está com status PENDING na Meta; só APPROVED pode ser usado.", null)));

        mockMvc.perform(get(basePath + "/disponiveis"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$[0].compativel").value(true))
                .andExpect(jsonPath("$[1].motivo").value(org.hamcrest.Matchers.containsString("PENDING")));
    }

    @Test
    void mapearRetorna200EPassaOTipoDoPath() throws Exception {
        when(templateService.upsert(any(), any(), any())).thenReturn(resposta());

        mockMvc.perform(put(basePath + "/SINISTRO_STATUS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("aviso_sinistro", "pt_BR", true)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.active").value(true));

        verify(templateService).upsert(any(), eq(NotificationType.SINISTRO_STATUS), any());
    }

    @Test
    void removerRetorna204() throws Exception {
        mockMvc.perform(delete(basePath + "/SINISTRO_STATUS")).andExpect(status().isNoContent());
        verify(templateService).delete(any(), eq(NotificationType.SINISTRO_STATUS));
    }

    /** Tenant divergente do JWT nunca chega ao service — a validação é a primeira linha do handler. */
    @Test
    void tenantDivergenteDoJwtRetorna403ENaoChegaAoService() throws Exception {
        doThrow(new AccessDeniedException("Tenant-wide access denied"))
                .when(tenantAccessValidator).validateTenantWideAccess(any());

        mockMvc.perform(get(basePath)).andExpect(status().isForbidden());

        verifyNoInteractions(templateService);
    }

    @Test
    void tipoDeNotificacaoInvalidoNoPathRetorna400() throws Exception {
        mockMvc.perform(put(basePath + "/NAO_EXISTE")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("aviso_sinistro", "pt_BR", true)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(templateService);
    }

    @Test
    void nomeDeTemplateForaDoPadraoDaMetaRetorna400() throws Exception {
        mockMvc.perform(put(basePath + "/SINISTRO_STATUS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("aviso sinistro!", "pt_BR", true)))
                .andExpect(status().isBadRequest());

        verifyNoInteractions(templateService);
    }

    @Test
    void tenantSemConfiguracaoDaWabaRetorna400() throws Exception {
        when(templateService.upsert(any(), any(), any()))
                .thenThrow(new IllegalArgumentException("Configure whatsappWabaId antes de cadastrar templates"));

        mockMvc.perform(put(basePath + "/SINISTRO_STATUS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("aviso_sinistro", "pt_BR", true)))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.message").value(org.hamcrest.Matchers.containsString("whatsappWabaId")));
    }

    @Test
    void metaForaDoArRetorna502() throws Exception {
        when(templateService.upsert(any(), any(), any()))
                .thenThrow(new ExternalApiException("A Meta recusou a consulta aos templates (503)."));

        mockMvc.perform(put(basePath + "/SINISTRO_STATUS")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content(corpo("aviso_sinistro", "pt_BR", true)))
                .andExpect(status().isBadGateway());
    }

    @Test
    void removerOqueNaoExisteRetorna404() throws Exception {
        doThrow(new jakarta.persistence.EntityNotFoundException("Nenhum template mapeado para SINISTRO_STATUS"))
                .when(templateService).delete(any(), any());

        mockMvc.perform(delete(basePath + "/SINISTRO_STATUS")).andExpect(status().isNotFound());
    }

    /**
     * MANAGER e SELLER são escopados por unidade; esta configuração vale para a operadora inteira.
     * A segunda barreira é o {@code validateTenantWideAccess} — mas a anotação é a primeira, e é aqui
     * que uma regressão ("liberar MANAGER para o gerente configurar") apareceria.
     */
    @Test
    void managerESellerEstaoForaDeTodosOsEndpoints() {
        for (Method method : TenantWhatsAppTemplateController.class.getDeclaredMethods()) {
            PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
            if (preAuthorize == null) {
                continue;
            }
            assertThat(preAuthorize.value())
                    .as("endpoint %s não pode liberar MANAGER nem SELLER", method.getName())
                    .isEqualTo("hasAnyRole('OWNER', 'ADMIN')");
        }
    }

    /** Nenhum handler pode ficar sem autorização explícita. */
    @Test
    void todoHandlerDeclaraSuasRoles() {
        long handlers = Arrays.stream(TenantWhatsAppTemplateController.class.getDeclaredMethods())
                .filter(m -> Modifier.isPublic(m.getModifiers()))
                .filter(m -> !m.isSynthetic())
                .count();
        long autorizados = Arrays.stream(TenantWhatsAppTemplateController.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(PreAuthorize.class))
                .count();

        assertThat(autorizados).isEqualTo(handlers).isEqualTo(4);
    }

    /** Todo handler valida o acesso tenant-wide antes de qualquer coisa. */
    @Test
    void todoHandlerValidaOAcessoTenantWide() throws Exception {
        when(templateService.list(any())).thenReturn(List.of());
        when(templateService.listAvailable(any())).thenReturn(List.of());
        when(templateService.upsert(any(), any(), any())).thenReturn(resposta());

        mockMvc.perform(get(basePath));
        mockMvc.perform(get(basePath + "/disponiveis"));
        mockMvc.perform(put(basePath + "/SINISTRO_STATUS")
                .contentType(MediaType.APPLICATION_JSON).content(corpo("aviso_sinistro", "pt_BR", true)));
        mockMvc.perform(delete(basePath + "/SINISTRO_STATUS"));

        verify(tenantAccessValidator, org.mockito.Mockito.times(4)).validateTenantWideAccess(any());
    }
}
