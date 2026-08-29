package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.TenantWhatsAppTemplateService;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.TenantWhatsAppTemplateRepository;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.MessageTemplate;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateComponentDefinition;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.when;

/**
 * Prova contra o Postgres de verdade o que o teste de unidade não alcança: o {@code upsert} roda
 * <b>sem transação externa</b> — de propósito, para não prender uma conexão do pool durante a chamada
 * HTTP à Meta —, então cada operação de repositório é uma transação própria e a linha existente chega
 * ao {@code save} <b>destacada</b>. Se esse merge não funcionasse, os testes com repositório mockado
 * continuariam verdes e a falha só apareceria no primeiro cadastro real.
 *
 * <p><b>Deliberadamente não é {@code @Transactional}:</b> uma transação envolvendo o teste mascararia
 * exatamente o comportamento sob teste, dando ao service uma sessão aberta que ele não tem em produção.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class TenantWhatsAppTemplateIntegrationTest {

    private static final UUID SEEDED_OWNER_ID = UUID.fromString("a0000000-0000-0000-0000-000000000001");
    private static final NotificationType TIPO = NotificationType.SINISTRO_STATUS;

    @Autowired private TenantWhatsAppTemplateService service;
    @Autowired private TenantRepository tenantRepository;
    @Autowired private TenantWhatsAppTemplateRepository templateRepository;

    @MockitoBean private WhatsAppCloudApiClient cloudApiClient;

    private UUID tenantId;

    @BeforeEach
    void setUp() {
        Tenant tenant = tenantRepository.save(Tenant.builder()
                .slug("hsm-" + UUID.randomUUID().toString().substring(0, 8))
                .name("HSM Test Tenant")
                .ownerId(SEEDED_OWNER_ID)
                .active(true)
                .whatsappWabaId("waba-int")
                .whatsappAccessToken("EAAtoken")
                .build());
        tenantId = tenant.getId();

        when(cloudApiClient.listMessageTemplates(anyString(), anyString())).thenReturn(List.of(
                naMeta("aviso_sinistro"), naMeta("aviso_novo")));
    }

    private static MessageTemplate naMeta(String nome) {
        return new MessageTemplate("1", nome, "pt_BR", "APPROVED", "UTILITY",
                List.of(new TemplateComponentDefinition("BODY", null, "Olá {{1}}, {{2}}", null, null)));
    }

    private static TenantWhatsAppTemplateRequest req(String nome, Boolean ativo) {
        return new TenantWhatsAppTemplateRequest(nome, "pt_BR", ativo);
    }

    @Test
    void criaAlteraEDesativaAMesmaLinhaSemTransacaoExterna() {
        var criado = service.upsert(tenantId, TIPO, req("aviso_sinistro", true));
        assertThat(criado.templateName()).isEqualTo("aviso_sinistro");

        // O merge da linha destacada: sem ele, isto estouraria ou inseriria uma segunda linha,
        // violando a UNIQUE (tenant_id, notification_type).
        var alterado = service.upsert(tenantId, TIPO, req("aviso_novo", true));
        assertThat(alterado.id()).isEqualTo(criado.id());
        assertThat(alterado.templateName()).isEqualTo("aviso_novo");

        var desativado = service.upsert(tenantId, TIPO, req("aviso_novo", false));
        assertThat(desativado.id()).isEqualTo(criado.id());
        assertThat(desativado.active()).isFalse();

        assertThat(templateRepository.findAllByTenantIdOrderByNotificationType(tenantId)).hasSize(1);
        // Desativado deixa de ser encontrado pelo finder que o envio usa — é o efeito esperado.
        assertThat(templateRepository.findByTenantIdAndNotificationTypeAndActiveTrue(tenantId, TIPO)).isEmpty();
    }

    @Test
    void removerLiberaOSlotDoTipoParaUmMapeamentoNovo() {
        service.upsert(tenantId, TIPO, req("aviso_sinistro", true));
        service.delete(tenantId, TIPO);

        assertThat(templateRepository.findAllByTenantIdOrderByNotificationType(tenantId)).isEmpty();

        var recriado = service.upsert(tenantId, TIPO, req("aviso_novo", true));
        assertThat(recriado.templateName()).isEqualTo("aviso_novo");
    }

    /** A UNIQUE da V54 é o backstop da corrida entre dois administradores. */
    @Test
    void aUniquePorTipoContinuaValendoNoBanco() {
        service.upsert(tenantId, TIPO, req("aviso_sinistro", true));

        var duplicata = br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate
                .builder()
                .tenant(tenantRepository.findById(tenantId).orElseThrow())
                .notificationType(TIPO)
                .templateName("aviso_novo")
                .languageCode("pt_BR")
                .active(true)
                .build();

        assertThatThrownBy(() -> templateRepository.saveAndFlush(duplicata))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    /** Cada tenant enxerga só o próprio mapa, mesmo com o mesmo NotificationType. */
    @Test
    void oMapaDeUmTenantNaoAlcancaOOutro() {
        Tenant outro = tenantRepository.save(Tenant.builder()
                .slug("hsm-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Outro Tenant")
                .ownerId(SEEDED_OWNER_ID)
                .active(true)
                .whatsappWabaId("waba-outra")
                .whatsappAccessToken("EAAoutro")
                .build());

        service.upsert(tenantId, TIPO, req("aviso_sinistro", true));

        assertThat(service.list(tenantId)).hasSize(1);
        assertThat(service.list(outro.getId())).isEmpty();
        assertThat(templateRepository.findByTenantIdAndNotificationType(outro.getId(), TIPO)).isEmpty();
    }
}
