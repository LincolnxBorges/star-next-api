package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.NotificationResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.NotificationQueryService;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationChannel;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationSourceType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import br.com.starprotecaoai.starprotecaoapi.shared.security.TenantAccessValidator;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.web.PageableHandlerMethodArgumentResolver;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.lang.reflect.Method;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * Standalone setup + {@code GlobalExceptionHandler}, como {@code PublicControllerValidationTest}:
 * este repositório não usa {@code @WebMvcTest} em lugar nenhum.
 *
 * <p>A consequência é que {@code @PreAuthorize} não roda aqui — por isso o teste de RBAC é feito
 * <b>sobre a anotação</b>. Não é um atalho: o invariante que importa ("SELLER não vê este histórico")
 * vive na anotação, e é exatamente lá que uma regressão aconteceria.
 */
@ExtendWith(MockitoExtension.class)
class NotificationControllerTest {

    private final UUID tenantId = UUID.randomUUID();
    private final UUID unitId = UUID.randomUUID();
    private final UUID notificationId = UUID.randomUUID();
    private final String basePath = "/api/v1/tenants/" + UUID.randomUUID() + "/units/" + UUID.randomUUID()
            + "/notifications";

    @Mock private NotificationQueryService notificationQueryService;
    @Mock private TenantAccessValidator tenantAccessValidator;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new NotificationController(notificationQueryService, tenantAccessValidator))
                .setCustomArgumentResolvers(new PageableHandlerMethodArgumentResolver())
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private NotificationResponse response(NotificationStatus status) {
        return new NotificationResponse(notificationId, NotificationChannel.EMAIL,
                NotificationType.SINISTRO_STATUS, status, "associado@example.com", "Maria",
                "Seu sinistro foi aprovado", "Seu sinistro foi analisado e aprovado.",
                NotificationSourceType.SINISTRO, UUID.randomUUID(), 1,
                OffsetDateTime.now(), null, OffsetDateTime.now(), null, "resend-msg-123",
                OffsetDateTime.now());
    }

    @Test
    void listReturns200AndDelegatesTheFiltersToTheService() throws Exception {
        when(notificationQueryService.list(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response(NotificationStatus.ENVIADO)), PageRequest.of(0, 20), 1));

        mockMvc.perform(get(basePath).param("status", "ENVIADO").param("channel", "EMAIL"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.content[0].status").value("ENVIADO"))
                .andExpect(jsonPath("$.content[0].recipient").value("associado@example.com"));

        verify(notificationQueryService).list(any(), eq(NotificationStatus.ENVIADO),
                eq(NotificationChannel.EMAIL), any(), any(), any(), any(), any(Pageable.class));
    }

    /** O payload nunca sai da API: são variáveis de template, não informação de suporte. */
    @Test
    void listNeverExposesThePayloadOrTheInternalJobColumns() throws Exception {
        when(notificationQueryService.list(any(), any(), any(), any(), any(), any(), any(), any()))
                .thenReturn(new PageImpl<>(List.of(response(NotificationStatus.ENVIADO)), PageRequest.of(0, 20), 1));

        String body = mockMvc.perform(get(basePath)).andReturn().getResponse().getContentAsString();

        assertThat(body).doesNotContain("payload").doesNotContain("claimToken").doesNotContain("dedupeKey");
    }

    /** Tenant divergente do JWT nunca chega ao service — a validação é a primeira linha do handler. */
    @Test
    void listReturns403WhenTheTenantDoesNotMatchTheJwt() throws Exception {
        doThrow(new AccessDeniedException("Tenant access denied"))
                .when(tenantAccessValidator).validateUnitAccess(any(), any());

        mockMvc.perform(get(basePath)).andExpect(status().isForbidden());

        verifyNoInteractions(notificationQueryService);
    }

    @Test
    void retryOnAnAlreadySentNotificationReturns400() throws Exception {
        when(notificationQueryService.retry(any(), any()))
                .thenThrow(new IllegalArgumentException(
                        "Só é possível reenviar notificação com status FALHOU. Status atual: ENVIADO"));

        mockMvc.perform(post(basePath + "/" + notificationId + "/retry"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void retryReturns200WithTheRequeuedNotification() throws Exception {
        when(notificationQueryService.retry(any(), any())).thenReturn(response(NotificationStatus.PENDENTE));

        mockMvc.perform(post(basePath + "/" + notificationId + "/retry"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.status").value("PENDENTE"));
    }

    /**
     * SELLER fora dos três endpoints, e {@code retry} restrito a OWNER/ADMIN.
     *
     * <p>{@code Notification} não tem {@code seller_id} — {@code DataScopeSpecs.ownedBySeller} não a
     * alcança — e a tabela guarda contato de associados de toda a unidade. Se alguém adicionar SELLER
     * aqui "para o vendedor acompanhar os avisos dele", isto quebra e explica por quê.
     */
    @Test
    void sellerIsExcludedFromEveryEndpoint() throws Exception {
        for (Method method : NotificationController.class.getDeclaredMethods()) {
            PreAuthorize preAuthorize = method.getAnnotation(PreAuthorize.class);
            if (preAuthorize == null) {
                continue;
            }
            assertThat(preAuthorize.value())
                    .as("endpoint %s não pode liberar SELLER", method.getName())
                    .doesNotContain("SELLER");
        }

        assertThat(NotificationController.class.getMethod("retry", UUID.class, UUID.class, UUID.class)
                .getAnnotation(PreAuthorize.class).value())
                .isEqualTo("hasAnyRole('OWNER', 'ADMIN')");
    }

    /** Nenhum handler pode ficar sem autorização explícita. */
    @Test
    void everyHandlerDeclaresItsRoles() {
        long handlers = java.util.Arrays.stream(NotificationController.class.getDeclaredMethods())
                .filter(m -> java.lang.reflect.Modifier.isPublic(m.getModifiers()))
                .filter(m -> !m.isSynthetic())
                .count();
        long authorized = java.util.Arrays.stream(NotificationController.class.getDeclaredMethods())
                .filter(m -> m.isAnnotationPresent(PreAuthorize.class))
                .count();

        assertThat(authorized).isEqualTo(handlers).isEqualTo(3);
    }
}
