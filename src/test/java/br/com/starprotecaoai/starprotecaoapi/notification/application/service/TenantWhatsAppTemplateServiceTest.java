package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateRequest;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.TenantWhatsAppTemplateRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.MessageTemplate;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateComponentDefinition;
import jakarta.persistence.EntityNotFoundException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.http.HttpStatus;
import org.springframework.web.client.HttpClientErrorException;
import org.springframework.web.client.HttpServerErrorException;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantWhatsAppTemplateServiceTest {

    private static final NotificationType TIPO = NotificationType.SINISTRO_STATUS;

    @Mock private TenantWhatsAppTemplateRepository templateRepository;
    @Mock private TenantRepository tenantRepository;
    @Mock private WhatsAppCloudApiClient cloudApiClient;

    private TenantWhatsAppTemplateService service;

    private final UUID tenantId = UUID.randomUUID();
    private Tenant tenant;

    @BeforeEach
    void setUp() {
        service = new TenantWhatsAppTemplateService(templateRepository, tenantRepository, cloudApiClient);
        tenant = new Tenant();
        tenant.setName("Operadora X");
        tenant.setWhatsappWabaId("waba-1");
        tenant.setWhatsappAccessToken("EAAtoken");
    }

    private void tenantExiste() {
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.of(tenant));
    }

    private static MessageTemplate naMeta(String nome, String idioma, String status) {
        return new MessageTemplate("1", nome, idioma, status, "UTILITY",
                List.of(new TemplateComponentDefinition("BODY", null, "Olá {{1}}, {{2}}", null, null)));
    }

    private TenantWhatsAppTemplateRequest req(String nome, String idioma, Boolean ativo) {
        return new TenantWhatsAppTemplateRequest(nome, idioma, ativo);
    }

    private void salvaDevolvendoOMesmo() {
        when(templateRepository.save(any(TenantWhatsAppTemplate.class)))
                .thenAnswer(i -> i.getArgument(0));
    }

    // --- leitura ---

    @Test
    void listaSomenteAsLinhasDoTenant() {
        var linha = TenantWhatsAppTemplate.builder()
                .tenant(tenant).notificationType(TIPO)
                .templateName("aviso_sinistro").languageCode("pt_BR").active(true).build();
        when(templateRepository.findAllByTenantIdOrderByNotificationType(tenantId)).thenReturn(List.of(linha));

        var resultado = service.list(tenantId);

        assertThat(resultado).singleElement()
                .satisfies(r -> assertThat(r.templateName()).isEqualTo("aviso_sinistro"));
        verify(templateRepository).findAllByTenantIdOrderByNotificationType(tenantId);
        verifyNoInteractions(cloudApiClient);
    }

    @Test
    void listarDisponiveisMarcaCadaTemplateComoCompativelOuNao() {
        tenantExiste();
        var incompativel = new MessageTemplate("2", "so_um_param", "pt_BR", "APPROVED", "UTILITY",
                List.of(new TemplateComponentDefinition("BODY", null, "Olá {{1}}", null, null)));
        when(cloudApiClient.listMessageTemplates("waba-1", "EAAtoken"))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "APPROVED"), incompativel));

        var disponiveis = service.listAvailable(tenantId);

        assertThat(disponiveis).hasSize(2);
        assertThat(disponiveis.getFirst().compativel()).isTrue();
        assertThat(disponiveis.getFirst().parametrosDoCorpo()).isEqualTo(2);
        assertThat(disponiveis.get(1).compativel()).isFalse();
        assertThat(disponiveis.get(1).motivo()).contains("{{1}} e {{2}}");
    }

    // --- pré-requisitos de configuração ---

    @Test
    void semWabaIdOuAccessTokenLancaIllegalArgumentEnaoChamaAMeta() {
        tenant.setWhatsappWabaId(null);
        tenantExiste();

        assertThatThrownBy(() -> service.listAvailable(tenantId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Configure whatsappWabaId");

        tenant.setWhatsappWabaId("waba-1");
        tenant.setWhatsappAccessToken("  ");
        assertThatThrownBy(() -> service.listAvailable(tenantId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Configure whatsappAccessToken");

        verifyNoInteractions(cloudApiClient);
    }

    @Test
    void tenantInexistenteVira404() {
        when(tenantRepository.findById(tenantId)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.listAvailable(tenantId))
                .isInstanceOf(EntityNotFoundException.class);
    }

    // --- validação do alvo na Meta ---

    @Test
    void criaOMapeamentoQuandoOTemplateExisteEstaAprovadoEcabeNoFormato() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "APPROVED")));
        salvaDevolvendoOMesmo();

        var resposta = service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", null));

        assertThat(resposta.templateName()).isEqualTo("aviso_sinistro");
        assertThat(resposta.languageCode()).isEqualTo("pt_BR");
        assertThat(resposta.active()).isTrue();
    }

    @Test
    void recusaNomeQueNaoExisteNaWaba() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("outro_nome", "pt_BR", "APPROVED")));

        assertThatThrownBy(() -> service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", true)))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Nenhum template chamado 'aviso_sinistro'");
        verify(templateRepository, never()).save(any());
    }

    /** O erro mais comum do onboarding: o template está lá, aprovado, mas em outro idioma. */
    @Test
    void quandoOTemplateExisteEmOutroIdiomaAmensagemDizQual() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "en_US", "APPROVED")));

        assertThatThrownBy(() -> service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", true)))
                .hasMessageContaining("não no idioma pt_BR")
                .hasMessageContaining("en_US");
    }

    @Test
    void recusaTemplateNaoAprovado() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "PENDING")));

        assertThatThrownBy(() -> service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", true)))
                .hasMessageContaining("PENDING");
    }

    @Test
    void normalizaONomeParaMinusculasAntesDeCompararEgravar() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "APPROVED")));
        salvaDevolvendoOMesmo();

        var resposta = service.upsert(tenantId, TIPO, req("  Aviso_Sinistro  ", "pt_BR", true));

        assertThat(resposta.templateName()).isEqualTo("aviso_sinistro");
    }

    /** Nome e idioma são gravados como a Meta os reporta — é esse par que o envio vai mandar. */
    @Test
    void gravaONomeEidiomaExatamenteComoAMetaReporta() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "APPROVED")));
        salvaDevolvendoOMesmo();

        service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_br", true));

        var captor = ArgumentCaptor.forClass(TenantWhatsAppTemplate.class);
        verify(templateRepository).save(captor.capture());
        assertThat(captor.getValue().getLanguageCode()).isEqualTo("pt_BR");
    }

    @Test
    void substituiOMapeamentoExistenteEmVezDeConflitar() {
        tenantExiste();
        var existente = TenantWhatsAppTemplate.builder()
                .tenant(tenant).notificationType(TIPO)
                .templateName("nome_antigo").languageCode("pt_BR").active(true).build();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO))
                .thenReturn(Optional.of(existente));
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("nome_novo", "pt_BR", "APPROVED")));
        salvaDevolvendoOMesmo();

        var resposta = service.upsert(tenantId, TIPO, req("nome_novo", "pt_BR", true));

        assertThat(resposta.templateName()).isEqualTo("nome_novo");
        verify(templateRepository).save(existente);
    }

    // --- a regra do "consulta a Meta quando o resultado for ativo" ---

    @Test
    void desativarNaoChamaAMeta() {
        tenantExiste();
        var existente = TenantWhatsAppTemplate.builder()
                .tenant(tenant).notificationType(TIPO)
                .templateName("reprovado_na_meta").languageCode("pt_BR").active(true).build();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO))
                .thenReturn(Optional.of(existente));
        salvaDevolvendoOMesmo();

        var resposta = service.upsert(tenantId, TIPO, req("reprovado_na_meta", "pt_BR", false));

        assertThat(resposta.active()).isFalse();
        verifyNoInteractions(cloudApiClient);
    }

    @Test
    void reativarRevalidaNaMeta() {
        tenantExiste();
        var existente = TenantWhatsAppTemplate.builder()
                .tenant(tenant).notificationType(TIPO)
                .templateName("aviso_sinistro").languageCode("pt_BR").active(false).build();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO))
                .thenReturn(Optional.of(existente));
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenReturn(List.of(naMeta("aviso_sinistro", "pt_BR", "REJECTED")));

        assertThatThrownBy(() -> service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", true)))
                .hasMessageContaining("REJECTED");
        verify(templateRepository, never()).save(any());
    }

    // --- tradução de erro da Meta ---

    @Test
    void credencialRecusadaPelaMetaVira400EnaoLevaOtokenNaMensagem() {
        tenantExiste();
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.UNAUTHORIZED, "Unauthorized",
                        org.springframework.http.HttpHeaders.EMPTY,
                        "{\"error\":{\"message\":\"token EAAtoken invalido\"}}".getBytes(), null));

        assertThatThrownBy(() -> service.listAvailable(tenantId))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("whatsapp_business_management")
                .hasMessageNotContaining("EAAtoken");
    }

    @Test
    void rateLimitDaMetaVira502ComOrientacaoDeTentarDepois() {
        tenantExiste();
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenThrow(HttpClientErrorException.create(HttpStatus.TOO_MANY_REQUESTS, "Too Many Requests",
                        org.springframework.http.HttpHeaders.EMPTY, new byte[0], null));

        assertThatThrownBy(() -> service.listAvailable(tenantId))
                .isInstanceOf(ExternalApiException.class)
                .hasMessageContaining("429");
    }

    /** Meta fora do ar sobe como 502 e nada é gravado — sem escape hatch, de propósito. */
    @Test
    void metaForaDoArPropagaExternalApiExceptionEnadaEGravado() {
        tenantExiste();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        when(cloudApiClient.listMessageTemplates(anyString(), anyString()))
                .thenThrow(new ExternalApiException("Falha ao consultar os templates da WABA na Meta: timeout",
                        new HttpServerErrorException(HttpStatus.BAD_GATEWAY)));

        assertThatThrownBy(() -> service.upsert(tenantId, TIPO, req("aviso_sinistro", "pt_BR", true)))
                .isInstanceOf(ExternalApiException.class);
        verify(templateRepository, never()).save(any());
    }

    // --- remoção ---

    @Test
    void removerApagaALinhaELiberaOslotDoTipo() {
        var existente = TenantWhatsAppTemplate.builder()
                .tenant(tenant).notificationType(TIPO).templateName("x").languageCode("pt_BR").build();
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO))
                .thenReturn(Optional.of(existente));

        service.delete(tenantId, TIPO);

        verify(templateRepository).delete(existente);
        verifyNoInteractions(cloudApiClient);
    }

    @Test
    void removerOqueNaoExisteVira404() {
        when(templateRepository.findByTenantIdAndNotificationType(tenantId, TIPO)).thenReturn(Optional.empty());
        assertThatThrownBy(() -> service.delete(tenantId, TIPO))
                .isInstanceOf(EntityNotFoundException.class);
    }
}
