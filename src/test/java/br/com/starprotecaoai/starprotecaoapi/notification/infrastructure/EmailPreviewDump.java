package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;
import br.com.starprotecaoai.starprotecaoapi.notification.application.message.*;
import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Map;
import java.time.OffsetDateTime;
import java.util.UUID;

/**
 * Despeja os e-mails renderizados em HTML para inspeção visual — {@code -Demail.preview.dir=/algum/dir}.
 *
 * <p>Opt-in por variável de ambiente (o Gradle não repassa {@code -D} para a JVM de teste): é
 * ferramenta de revisão de design, não asserção. Quem valida o
 * conteúdo é o {@link EmailTemplateRenderTest}.
 */
@EnabledIfEnvironmentVariable(named = "EMAIL_PREVIEW_DIR", matches = ".+")
class EmailPreviewDump {

    private final SpringTemplateEngine engine = engine();

    private static SpringTemplateEngine engine() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");
        SpringTemplateEngine engine = new SpringTemplateEngine();
        engine.setTemplateResolver(resolver);
        return engine;
    }

    private NotificationContext context() {
        return new NotificationContext(UUID.randomUUID(), "Guardião Proteção Veicular", null, "#1F4D33",
                null, null, UUID.randomUUID(), "Filial Campinas", "(19) 99612-4408",
                "contato@guardiaoprotege.com.br", "Av. Francisco Glicério, 1200 · Campinas/SP",
                "34.812.907/0001-55", null, null, false);
    }

    private void dump(String file, NotificationType type, NotificationContent content) throws Exception {
        Context ctx = new Context();
        // Token e base fictícios só para a prévia exibir o rodapé COM o link "Descadastrar" (V55) —
        // é justamente o pedaço novo que se quer conferir a olho.
        Map<String, Object> vars = new java.util.HashMap<>(content.vars());
        vars.put("unsubscribeToken", "8b0f5a6c-3d4e-4f1a-9c2b-7e5d1a0f3b62");
        ctx.setVariables(NotificationBranding.apply(vars, context(), type, "https://api.starnext.com.br"));
        ctx.setVariable("emailSubject", content.subject());
        Path out = Path.of(System.getenv("EMAIL_PREVIEW_DIR"), file + ".html");
        Files.writeString(out, engine.process("email/" + type.emailTemplate(), ctx));
    }

    @Test
    void dumpAll() throws Exception {
        OffsetDateTime now = OffsetDateTime.parse("2026-08-28T10:00:00-03:00");

        dump("1-cotacao-aprovada", NotificationType.QUOTATION_DECISION,
                QuotationMessages.decision("Ricardo Alves de Souza", "RKA2B47", "Honda Civic EXL 2021",
                        QuotationStatus.APPROVED, new BigDecimal("189.90"), new BigDecimal("612.50"),
                        new BigDecimal("490.00"), new BigDecimal("250.00"), now.plusDays(7), "Camila Andrade"));

        dump("2-cotacao-rejeitada", NotificationType.QUOTATION_DECISION,
                QuotationMessages.decision("Ricardo Alves", "RKA2B47", "Honda Civic EXL 2021",
                        QuotationStatus.REJECTED, null, null, null, null, null, null));

        dump("3-sinistro-aberto", NotificationType.SINISTRO_STATUS,
                SinistroMessages.statusChange("Marina Duarte", "SIN-48213", SinistroStatus.ABERTO,
                        SinistroType.COLISAO, now.minusDays(2), "Toyota Corolla XEI 2020", "FBR3C19",
                        new BigDecimal("18000.00"), null, null));

        dump("4-sinistro-aprovado", NotificationType.SINISTRO_STATUS,
                SinistroMessages.statusChange("Marina Duarte", "SIN-48213", SinistroStatus.APROVADO,
                        SinistroType.COLISAO, now.minusDays(2), "Toyota Corolla XEI 2020", "FBR3C19",
                        null, new BigDecimal("18000.00"), null));

        dump("5-sinistro-negado", NotificationType.SINISTRO_STATUS,
                SinistroMessages.statusChange("Marina Duarte", "SIN-48213", SinistroStatus.NEGADO,
                        SinistroType.ALAGAMENTO, now.minusDays(2), "Toyota Corolla XEI 2020", "FBR3C19",
                        null, null, "Evento fora da cobertura contratada no plano vigente."));

        dump("6-contrato-boas-vindas", NotificationType.CONTRACT_WELCOME,
                ContractMessages.welcome("Ricardo Alves de Souza", "2026-0027", "RKA2B47",
                        new BigDecimal("189.90"), now));

        dump("7-contrato-suspenso", NotificationType.CONTRACT_STATUS,
                ContractMessages.statusChange("Ricardo Alves", "2026-0027", ContractStatus.SUSPENDED));

        dump("8-mensalidade-a-vencer", NotificationType.PAYMENT_DUE_SOON,
                FinancialMessages.dueSoon("Ricardo Alves", "2026-0027", new BigDecimal("189.90"), now.plusDays(3)));

        dump("9-mensalidade-vencida", NotificationType.PAYMENT_OVERDUE,
                FinancialMessages.overdue("Ricardo Alves", "2026-0027", new BigDecimal("189.90"), now.minusDays(1)));

        dump("10-vendedor-oportunidade", NotificationType.SELLER_OPPORTUNITY,
                SellerMessages.newOpportunity("João Vendedor",
                        "Uma nova cotação foi atribuída a você — o cliente já viu o valor.",
                        "Maria Cliente", "11999998888", "ABC1D23"));

        dump("11-vendedor-lead", NotificationType.LEAD_STATUS_SELLER,
                SellerMessages.leadStatusChange("João Vendedor", "Maria Lead", "ABC1D23",
                        LeadStatus.NOVO, LeadStatus.EM_CONTATO));
    }
}
