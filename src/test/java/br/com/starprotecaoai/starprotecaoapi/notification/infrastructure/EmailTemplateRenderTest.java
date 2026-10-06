package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.ContractMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.EmailContent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.FinancialMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.NotificationContent;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.QuotationMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.SellerMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.SinistroMessages;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Renderiza a cadeia inteira — {@code *Messages} → {@code NotificationBranding} → template — e assere
 * sobre o HTML final.
 *
 * <p>É o teste que dá confiança no redesenho: um {@code th:replace} errado ou uma variável trocada
 * falha em <b>runtime</b>, na thread assíncrona, e o sintoma seria um associado recebendo e-mail vazio.
 *
 * <p>{@code SpringTemplateEngine}, e não o {@code TemplateEngine} puro: o dialeto padrão do Thymeleaf
 * avalia expressões com OGNL, que não está no classpath (o Boot usa SpEL via {@code SpringStandardDialect}).
 * Usar o mesmo motor de produção é o que faz este teste provar algo sobre produção.
 */
class EmailTemplateRenderTest {

    private SpringTemplateEngine templateEngine;
    private final ObjectMapper objectMapper = new ObjectMapper();

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);
    }

    private NotificationContext context() {
        return context("#1F4D33", null);
    }

    private NotificationContext context(String primaryColor, String logoUrl) {
        return new NotificationContext(UUID.randomUUID(), "Guardião Proteção Veicular", logoUrl, primaryColor,
                null, null, UUID.randomUUID(), "Filial Campinas", "(19) 99612-4408",
                "contato@guardiaoprotege.com.br", "Av. Francisco Glicério, 1200 · Campinas/SP",
                "34.812.907/0001-55", null, null, false);
    }

    private String render(NotificationType type, NotificationContent content, NotificationContext context) {
        Context ctx = new Context();
        ctx.setVariables(NotificationBranding.apply(content.vars(), context, type, null));
        return templateEngine.process("email/" + type.emailTemplate(), ctx);
    }

    /**
     * ⚠️ Renderiza a partir do payload <b>desserializado de JSON</b>, e não do mapa original.
     *
     * <p>É o caminho do retry, e é onde o desenho quebraria se as linhas fossem {@code record}: o SpEL
     * resolve {@code ${row.label}} num Map, mas num record procuraria {@code getLabel()}, que não
     * existe. Se alguém trocar {@code EmailContent.row(...)} por um record, este teste falha — e não a
     * reentrega em produção, três dias depois.
     */
    private String renderAfterJsonRoundTrip(NotificationType type, NotificationContent content,
                                            NotificationContext context) throws Exception {
        String payload = objectMapper.writeValueAsString(content.vars());
        Map<String, Object> restored = objectMapper.readValue(payload, new TypeReference<>() {});

        Context ctx = new Context();
        ctx.setVariables(NotificationBranding.apply(restored, context, type, null));
        return templateEngine.process("email/" + type.emailTemplate(), ctx);
    }

    private NotificationContent approvedQuotation() {
        return QuotationMessages.decision("Ricardo Alves de Souza", "RKA2B47", "Honda Civic EXL 2021",
                QuotationStatus.APPROVED, new BigDecimal("189.90"), new BigDecimal("490.00"),
                new BigDecimal("802.18"), new BigDecimal("2.00"),
                OffsetDateTime.parse("2026-08-05T12:00:00-03:00"), "Camila Andrade");
    }

    // ---------- Chrome compartilhado ----------

    @Test
    void everyEmailCarriesTheTenantBrandTheUnitAndTheRealFooter() {
        String html = render(NotificationType.QUOTATION_DECISION, approvedQuotation(), context());

        assertThat(html)
                .contains("Guardião Proteção Veicular")           // marca do tenant, não "Star Next"
                .contains("Filial Campinas")                       // unidade que envia, no cabeçalho
                .contains("#1F4D33")                               // cor do tenant no cabeçalho
                .contains("Av. Francisco Glicério, 1200 · Campinas/SP · CNPJ 34.812.907/0001-55")
                .contains("contato@guardiaoprotege.com.br · (19) 99612-4408")
                .contains("Enviado via plataforma Star Next");
    }

    /**
     * A cor da faixa é <b>semântica</b>, não a da marca: uma negativa não pode chegar na mesma cor de
     * uma aprovação só porque o tenant escolheu vermelho como cor institucional.
     */
    @Test
    void theStatusStripUsesSemanticColorNotTheBrandColor() {
        String approved = render(NotificationType.QUOTATION_DECISION, approvedQuotation(), context("#B91C1C", null));

        assertThat(approved).contains(EmailContent.SUCCESS[0]);   // verde de aprovado
        assertThat(approved).contains("COTAÇÃO APROVADA");
    }

    /** Sem opt-out implementado, nenhum e-mail promete um descadastro que o sistema não cumpre. */
    @Test
    void neverRendersAnUnsubscribeLinkWhileThereIsNoOptOut() {
        String html = render(NotificationType.QUOTATION_DECISION, approvedQuotation(), context());

        assertThat(html).doesNotContain("Descadastrar").doesNotContain("descadastr");
        assertThat(html).contains("Você recebeu este e-mail porque possui um cadastro ativo");
    }

    /** Destinatário interno é comunicação de trabalho — não leva nota de consumidor. */
    @Test
    void internalEmailsCarryNoConsumerLegalNote() {
        NotificationContent content = SellerMessages.newOpportunity("João Vendedor",
                "Uma nova cotação foi atribuída a você.", "Maria Cliente", "11999998888", "ABC1D23");

        assertThat(render(NotificationType.SELLER_OPPORTUNITY, content, context()))
                .doesNotContain("Você recebeu este e-mail porque");
    }

    // ---------- Cotação ----------

    @Test
    void approvedQuotationShowsTheWholeProposal() {
        String html = render(NotificationType.QUOTATION_DECISION, approvedQuotation(), context());

        assertThat(html)
                .contains("Boa notícia, Ricardo!")                 // primeiro nome, não o nome completo
                .contains("Honda Civic EXL 2021")
                .contains("Placa RKA2B47")
                .contains("Adesão").contains("R$ 490,00")          // adhesionFeeDiscounted, o que ele paga
                .contains("Mensalidade").contains("R$ 189,90").contains("/mês")
                .contains("Participação em caso de sinistro").contains("2% da FIPE (≈ R$ 802,18)")
                .contains("Para começar hoje")
                .contains("Cotação válida até 05/08/2026")
                .contains("Fale com seu consultor Camila Andrade");
    }

    /** Rejeitada não mostra tabela de valores — não há proposta — e não vaza o rejectionReason. */
    @Test
    void rejectedQuotationShowsNoPricingAndNoInternalReason() {
        NotificationContent content = QuotationMessages.decision("Ricardo", "RKA2B47", "Honda Civic",
                QuotationStatus.REJECTED, new BigDecimal("189.90"), null, null, null, null, null);

        String html = render(NotificationType.QUOTATION_DECISION, content, context());

        assertThat(html).doesNotContain("Para começar hoje").doesNotContain("R$ 189,90");
        assertThat(html).contains("COTAÇÃO NÃO APROVADA").contains("alternativas");
    }

    /**
     * Cotação sem adesão: a linha e o destaque "Para começar hoje" somem — "Adesão — —" no e-mail do
     * associado parece defeito — e o texto curto (WhatsApp) fala só da mensalidade.
     */
    @Test
    void rowsWithoutAValueAreOmittedEntirely() {
        NotificationContent content = QuotationMessages.decision("Ricardo", "RKA2B47", "Honda Civic",
                QuotationStatus.APPROVED, new BigDecimal("189.90"), null,
                new BigDecimal("802.18"), new BigDecimal("2.00"), null, null);

        String html = render(NotificationType.QUOTATION_DECISION, content, context());

        assertThat(html).doesNotContain("Adesão").doesNotContain("Para começar hoje");
        assertThat(html).contains("2% da FIPE (≈ R$ 802,18)");
        assertThat(content.body()).isEqualTo("Sua cotação foi aprovada. Mensalidade R$ 189,90.");
        assertThat(html).contains("Mensalidade");
        // Sem expiresAt nem vendedor, o rodapé fino cai para o convite genérico.
        assertThat(html).contains("Fale com a sua unidade");
    }

    // ---------- Sinistro ----------

    @Test
    void openSinistroShowsTheStepsAndTheDocumentChecklist() {
        NotificationContent content = SinistroMessages.statusChange("Marina Duarte", "SIN-48213",
                SinistroStatus.ABERTO, SinistroType.COLISAO,
                OffsetDateTime.parse("2026-08-26T09:00:00-03:00"), "Toyota Corolla XEI 2020",
                "FBR3C19", new BigDecimal("18000.00"), null, null);

        String html = render(NotificationType.SINISTRO_STATUS, content, context());

        assertThat(html)
                .contains("Marina, estamos com você.")
                .contains("SINISTRO ABERTO").contains("Protocolo #SIN-48213")
                .contains("Colisão")                               // enum humanizado
                .contains("26/08/2026")
                .contains("Toyota Corolla XEI 2020 · FBR3C19")
                .contains("O que acontece agora")
                .contains("Análise iniciada em até 24h.")
                .contains("Documentos que vamos precisar")
                .contains("Boletim de ocorrência (se houver)");
    }

    /** Fora de ABERTO não há checklist: pedir documento de novo a cada etapa é ruído. */
    @Test
    void laterSinistroStagesDropTheChecklist() {
        NotificationContent content = SinistroMessages.statusChange("Marina", "SIN-48213",
                SinistroStatus.APROVADO, SinistroType.COLISAO, OffsetDateTime.now(),
                "Toyota Corolla", "FBR3C19", null, new BigDecimal("18000.00"), null);

        String html = render(NotificationType.SINISTRO_STATUS, content, context());

        assertThat(html).doesNotContain("Documentos que vamos precisar");
        assertThat(html).contains("Valor aprovado").contains("R$ 18.000,00");
        assertThat(html).contains(EmailContent.SUCCESS[0]);
    }

    /**
     * ⚠️ Ao contrário do {@code rejectionReason} da cotação, o {@code denialReason} do sinistro <b>vai</b>
     * ao associado: negar sem dizer por quê é o silêncio que vira reclamação.
     */
    @Test
    void deniedSinistroTellsTheReason() {
        NotificationContent content = SinistroMessages.statusChange("Marina", "SIN-48213",
                SinistroStatus.NEGADO, SinistroType.COLISAO, OffsetDateTime.now(),
                "Toyota Corolla", "FBR3C19", null, null, "Evento fora da cobertura contratada.");

        String html = render(NotificationType.SINISTRO_STATUS, content, context());

        assertThat(html).contains("SINISTRO NÃO APROVADO")
                .contains("Motivo: Evento fora da cobertura contratada.")
                .contains(EmailContent.DANGER[0]);
    }

    // ---------- Contrato, cobrança e internos ----------

    @Test
    void contractWelcomeShowsTheContractAndHowToUseTheProtection() {
        NotificationContent content = ContractMessages.welcome("Ricardo Alves", "2026-0001", "RKA2B47",
                new BigDecimal("189.90"), OffsetDateTime.parse("2026-08-28T10:00:00-03:00"));

        assertThat(render(NotificationType.CONTRACT_WELCOME, content, context()))
                .contains("Bem-vindo, Ricardo!")
                .contains("PROTEÇÃO ATIVA").contains("2026-0001")
                .contains("28/08/2026").contains("R$ 189,90")
                .contains("Como acionar a sua proteção");
    }

    @Test
    void contractStatusChangeExplainsWhatChanged() {
        NotificationContent content = ContractMessages.statusChange("Ricardo", "2026-0001",
                ContractStatus.SUSPENDED);

        assertThat(render(NotificationType.CONTRACT_STATUS, content, context()))
                .contains("CONTRATO SUSPENSO")
                .contains("proteção está inativa")
                .contains(EmailContent.WARNING[0]);
    }

    /** Um template, dois tons: o que muda chega pronto nas variáveis. */
    @Test
    void paymentReminderChangesOnlyItsToneBetweenDueSoonAndOverdue() {
        OffsetDateTime due = OffsetDateTime.parse("2026-09-01T12:00:00-03:00");
        String dueSoon = render(NotificationType.PAYMENT_DUE_SOON,
                FinancialMessages.dueSoon("Ricardo", "2026-0001", new BigDecimal("189.90"), due), context());
        String overdue = render(NotificationType.PAYMENT_OVERDUE,
                FinancialMessages.overdue("Ricardo", "2026-0001", new BigDecimal("189.90"), due), context());

        assertThat(dueSoon).contains("MENSALIDADE A VENCER").contains(EmailContent.WARNING[0])
                .contains("01/09/2026").contains("R$ 189,90");
        assertThat(overdue).contains("MENSALIDADE EM ABERTO").contains(EmailContent.DANGER[0])
                .contains("Se o pagamento já foi feito");
    }

    @Test
    void leadStatusShowsTheTransitionToTheSeller() {
        NotificationContent content = SellerMessages.leadStatusChange("João Vendedor", "Maria Lead",
                "ABC1D23", LeadStatus.NOVO, LeadStatus.EM_CONTATO);

        assertThat(render(NotificationType.LEAD_STATUS_SELLER, content, context()))
                .contains("João, um lead seu mudou de status.")
                .contains("Maria Lead").contains("Novo").contains("Em contato");
    }

    // ---------- Retry ----------

    @Test
    void theRetryPathRendersIdenticallyToTheFirstAttempt() throws Exception {
        NotificationContent content = approvedQuotation();

        String first = render(NotificationType.QUOTATION_DECISION, content, context());
        String retry = renderAfterJsonRoundTrip(NotificationType.QUOTATION_DECISION, content, context());

        assertThat(retry).isEqualTo(first);
        assertThat(retry).contains("Para começar hoje").contains("R$ 490,00");
    }

    @Test
    void sinistroStepsAndChecklistSurviveTheJsonRoundTrip() throws Exception {
        NotificationContent content = SinistroMessages.statusChange("Marina", "SIN-48213",
                SinistroStatus.ABERTO, SinistroType.COLISAO, OffsetDateTime.now(),
                "Toyota Corolla", "FBR3C19", null, null, null);

        assertThat(renderAfterJsonRoundTrip(NotificationType.SINISTRO_STATUS, content, context()))
                .contains("Análise iniciada em até 24h.")
                .contains("Boletim de ocorrência (se houver)");
    }

    // ---------- Segurança ----------

    @Test
    void injectedCssNeverReachesTheRenderedHtml() {
        NotificationContext malicious = context("red; background:url(https://evil/x)", "javascript:alert(1)");

        String html = render(NotificationType.QUOTATION_DECISION, approvedQuotation(), malicious);

        assertThat(html).doesNotContain("evil").doesNotContain("javascript:")
                .contains(NotificationBranding.DEFAULT_PRIMARY_COLOR);
    }

    @Test
    void rendersTheLogoWhenTheTenantHasAValidOne() {
        assertThat(render(NotificationType.QUOTATION_DECISION, approvedQuotation(),
                context("#1F4D33", "https://cdn.op.com.br/logo.png")))
                .contains("https://cdn.op.com.br/logo.png");
    }
}
