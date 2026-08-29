package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.ApprovedWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateRequest;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.TenantWhatsAppTemplateResponse;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.entity.TenantWhatsAppTemplate;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.repository.TenantWhatsAppTemplateRepository;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.ExternalApiException;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.MessageTemplate;
import jakarta.persistence.EntityNotFoundException;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.client.HttpClientErrorException;

import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.UUID;

/**
 * Cadastro do mapa {@code NotificationType → template HSM aprovado} de um tenant.
 *
 * <p>Existe para tirar do banco um passo que era {@code INSERT} manual no onboarding. O ganho não é
 * conveniência: é <b>o erro aparecer na hora</b>. Sem validação, um nome digitado errado só se
 * manifesta no primeiro envio real, como {@code WHATSAPP/FALHOU} no histórico de um associado — e
 * ninguém está olhando o histórico no dia do cadastro.
 *
 * <h3>Uma regra só para decidir se consulta a Meta</h3>
 * <b>Valida sempre que o resultado da operação for uma linha {@code active = true}.</b> Isso cobre
 * criar, alterar e <i>reativar</i> — reativar sem revalidar reintroduziria exatamente o mapeamento que
 * a Meta reprovou, que é a razão de ele ter sido desligado. Desativar e remover nunca consultam:
 * desativa-se justamente quando a Meta reprovou, e exigir aprovação para desligar prenderia o
 * operador no problema.
 *
 * <h3>"A Meta está fora" ≠ "seu template está errado"</h3>
 * 401/403 é credencial do tenant → 400 com o que fazer. 429/5xx/timeout → 502. Sem essa separação, o
 * 502 vira caixa-preta e a próxima pessoa pede um bypass da validação — que não existe de propósito:
 * o único efeito de gravar sem validar é a falha tardia que esta feature veio eliminar.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class TenantWhatsAppTemplateService {

    private static final String IDIOMA_PADRAO = "pt_BR";

    private final TenantWhatsAppTemplateRepository templateRepository;
    private final TenantRepository tenantRepository;
    private final WhatsAppCloudApiClient cloudApiClient;

    @Transactional(readOnly = true)
    public List<TenantWhatsAppTemplateResponse> list(UUID tenantId) {
        return templateRepository.findAllByTenantIdOrderByNotificationType(tenantId).stream()
                .map(TenantWhatsAppTemplateResponse::from)
                .toList();
    }

    /**
     * Os templates que existem na WABA do tenant, cada um com o veredito de compatibilidade.
     *
     * <p><b>Sem {@code @Transactional} de propósito:</b> o método faz uma leitura curta e depois uma
     * chamada HTTP à Meta que pode levar até o teto de {@code spring.http.clients.read-timeout} por
     * página. Envolver tudo numa transação prenderia uma conexão do pool durante esse I/O externo —
     * a mesma classe de problema que o follow-up dos timeouts tratou. Não há atomicidade a proteger
     * aqui: é um SELECT e uma chamada de rede.
     */
    public List<ApprovedWhatsAppTemplateResponse> listAvailable(UUID tenantId) {
        return templatesDaWaba(carregarTenant(tenantId)).stream()
                .map(TenantWhatsAppTemplateService::descrever)
                .toList();
    }

    /**
     * Cria ou substitui o mapeamento do tipo. {@code PUT} e não {@code POST}+{@code PUT} porque a
     * coleção é um <b>mapa de chave fixa</b>: são 8 tipos, a UNIQUE garante uma linha por tipo, e a
     * chave vem do path. Com {@code POST}, trocar o nome de um template reprovado devolveria 409 e
     * prenderia quem já tinha o substituto aprovado na mão.
     */
    public TenantWhatsAppTemplateResponse upsert(UUID tenantId, NotificationType notificationType,
                                                 TenantWhatsAppTemplateRequest request) {
        Tenant tenant = carregarTenant(tenantId);

        String nome = normalizarNome(request.templateName());
        String idioma = request.languageCode() != null && !request.languageCode().isBlank()
                ? request.languageCode()
                : IDIOMA_PADRAO;
        boolean ativo = request.active() == null || request.active();

        TenantWhatsAppTemplate template = templateRepository
                .findByTenantIdAndNotificationType(tenantId, notificationType)
                .orElseGet(() -> TenantWhatsAppTemplate.builder()
                        .tenant(tenant)
                        .notificationType(notificationType)
                        .build());

        if (ativo) {
            MessageTemplate naMeta = exigirTemplateUsavel(tenant, nome, idioma);
            // Grava nome e idioma como a Meta os reporta: é esse par que o envio vai mandar, e uma
            // diferença de caixa aqui seria um 132001 no envio real.
            nome = naMeta.name();
            idioma = naMeta.language();
        }

        template.setTemplateName(nome);
        template.setLanguageCode(idioma);
        template.setActive(ativo);

        var salvo = templateRepository.save(template);
        log.info("Tenant {}: template HSM de {} mapeado para '{}' ({}), ativo={}",
                tenantId, notificationType, nome, idioma, ativo);
        return TenantWhatsAppTemplateResponse.from(salvo);
    }

    @Transactional
    public void delete(UUID tenantId, NotificationType notificationType) {
        var template = templateRepository.findByTenantIdAndNotificationType(tenantId, notificationType)
                .orElseThrow(() -> new EntityNotFoundException(
                        "Nenhum template mapeado para " + notificationType));
        templateRepository.delete(template);
        log.info("Tenant {}: mapeamento de template HSM de {} removido", tenantId, notificationType);
    }

    // --- interno ---

    private Tenant carregarTenant(UUID tenantId) {
        return tenantRepository.findById(tenantId)
                .orElseThrow(() -> new EntityNotFoundException("Tenant not found"));
    }

    /**
     * @throws IllegalArgumentException quando o template não existe na WABA, não está aprovado, ou não
     *                                  cabe no formato de envio desta plataforma.
     */
    private MessageTemplate exigirTemplateUsavel(Tenant tenant, String nome, String idioma) {
        List<MessageTemplate> daWaba = templatesDaWaba(tenant);

        Optional<MessageTemplate> exato = daWaba.stream()
                .filter(t -> nome.equalsIgnoreCase(t.name()) && idioma.equalsIgnoreCase(t.language()))
                .findFirst();

        if (exato.isEmpty()) {
            // Distinguir "nome não existe" de "existe em outro idioma" evita o loop mais comum do
            // onboarding: o template está lá, aprovado, só que em en_US.
            List<String> outrosIdiomas = daWaba.stream()
                    .filter(t -> nome.equalsIgnoreCase(t.name()))
                    .map(MessageTemplate::language)
                    .toList();
            if (!outrosIdiomas.isEmpty()) {
                throw new IllegalArgumentException(String.format(
                        "O template '%s' existe na WABA, mas não no idioma %s (disponível em: %s).",
                        nome, idioma, String.join(", ", outrosIdiomas)));
            }
            throw new IllegalArgumentException(String.format(
                    "Nenhum template chamado '%s' na WABA deste tenant. Confira o nome no Business "
                            + "Manager — ele é criado e aprovado lá, não aqui.", nome));
        }

        var veredito = WhatsAppTemplateCompatibility.avaliar(exato.get());
        if (!veredito.compativel()) {
            throw new IllegalArgumentException(veredito.motivo());
        }
        return exato.get();
    }

    private List<MessageTemplate> templatesDaWaba(Tenant tenant) {
        if (vazio(tenant.getWhatsappWabaId())) {
            throw new IllegalArgumentException("Configure whatsappWabaId antes de cadastrar templates");
        }
        if (vazio(tenant.getWhatsappAccessToken())) {
            throw new IllegalArgumentException("Configure whatsappAccessToken antes de cadastrar templates");
        }

        try {
            return cloudApiClient.listMessageTemplates(
                    tenant.getWhatsappWabaId(), tenant.getWhatsappAccessToken());
        } catch (HttpClientErrorException e) {
            throw traduzir(e);
        }
    }

    /**
     * Só o status code entra na mensagem. O corpo da resposta da Meta pode ecoar o que foi enviado —
     * inclusive o token — e esta mensagem chega ao cliente HTTP.
     */
    private RuntimeException traduzir(HttpClientErrorException e) {
        var status = e.getStatusCode();
        if (status.value() == 401 || status.value() == 403) {
            return new IllegalArgumentException(
                    "A Meta recusou a credencial deste tenant (" + status.value() + "). Verifique o "
                            + "whatsappAccessToken e se ele tem a permissão whatsapp_business_management na WABA.");
        }
        if (status.value() == 429) {
            return new ExternalApiException(
                    "A Meta está limitando as chamadas desta WABA (429). Tente novamente em alguns minutos.");
        }
        return new ExternalApiException("A Meta recusou a consulta aos templates (" + status.value() + ").");
    }

    private static ApprovedWhatsAppTemplateResponse descrever(MessageTemplate template) {
        var veredito = WhatsAppTemplateCompatibility.avaliar(template);
        return new ApprovedWhatsAppTemplateResponse(
                template.name(),
                template.language(),
                template.status(),
                template.category(),
                WhatsAppTemplateCompatibility.parametrosDoCorpo(template),
                veredito.compativel(),
                veredito.motivo(),
                veredito.aviso());
    }

    /** A Meta só aceita {@code [a-z0-9_]} no nome — normalizar evita um "não encontrei" enigmático. */
    private static String normalizarNome(String nome) {
        return nome == null ? null : nome.trim().toLowerCase(Locale.ROOT);
    }

    private static boolean vazio(String valor) {
        return valor == null || valor.isBlank();
    }
}
