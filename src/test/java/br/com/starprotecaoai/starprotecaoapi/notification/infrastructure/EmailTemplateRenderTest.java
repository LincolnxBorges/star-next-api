package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.thymeleaf.context.Context;
import org.thymeleaf.spring6.SpringTemplateEngine;
import org.thymeleaf.templatemode.TemplateMode;
import org.thymeleaf.templateresolver.ClassLoaderTemplateResolver;

import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que o layout branded da v2 realmente decora os três templates.
 *
 * <p>Sem isto, a única forma de descobrir que o {@code th:replace} está errado seria um associado
 * receber um e-mail vazio — o Thymeleaf falha em runtime, na thread assíncrona, longe de qualquer olho.
 *
 * <p>{@code TemplateEngine} standalone: não precisa de contexto Spring, só do resolver apontando para
 * o mesmo classpath de produção.
 */
class EmailTemplateRenderTest {

    private SpringTemplateEngine templateEngine;

    @BeforeEach
    void setUp() {
        ClassLoaderTemplateResolver resolver = new ClassLoaderTemplateResolver();
        resolver.setPrefix("templates/");
        resolver.setSuffix(".html");
        resolver.setTemplateMode(TemplateMode.HTML);
        resolver.setCharacterEncoding("UTF-8");

        // SpringTemplateEngine, e não o TemplateEngine puro: o dialeto padrão do Thymeleaf avalia
        // expressões com OGNL, que não está no classpath (o Boot usa SpEL via SpringStandardDialect).
        // Usar o mesmo motor de produção também é o que faz este teste provar algo sobre produção.
        templateEngine = new SpringTemplateEngine();
        templateEngine.setTemplateResolver(resolver);
    }

    private NotificationContext context(String logoUrl) {
        return new NotificationContext(UUID.randomUUID(), "Operadora X", logoUrl, "#FF8800",
                null, null, UUID.randomUUID(), "Unidade Centro", "(11) 3333-4444", "centro@op.com.br",
                null, null, false);
    }

    private String render(String template, Map<String, Object> vars, NotificationContext context) {
        Context ctx = new Context();
        ctx.setVariables(NotificationBranding.apply(vars, context));
        return templateEngine.process("email/" + template, ctx);
    }

    @Test
    void sinistroStatusCarriesTheTenantBrandAndTheUnitFooter() {
        String html = render("sinistro-status",
                Map.of("customerName", "Maria", "claimNumber", "SIN-2026-0001",
                        "statusMessage", "Seu sinistro foi aprovado."),
                context(null));

        assertThat(html).contains("Operadora X")          // marca do tenant, não "Star Next" fixo
                .contains("#FF8800")                       // cor do tenant, não o azul hardcoded
                .contains("Unidade Centro")
                .contains("(11) 3333-4444")
                .contains("centro@op.com.br")
                .contains("SIN-2026-0001")
                .contains("Seu sinistro foi aprovado.");
    }

    @Test
    void contractStatusCarriesTheTenantBrandAndTheUnitFooter() {
        String html = render("contract-status",
                Map.of("customerName", "Maria", "contractNumber", "2026-0001",
                        "statusMessage", "Seu contrato foi ativado."),
                context(null));

        assertThat(html).contains("Operadora X").contains("Unidade Centro").contains("2026-0001");
    }

    @Test
    void sellerOpportunityCarriesTheTenantBrandAndTheUnitFooter() {
        String html = render("seller-opportunity",
                Map.of("sellerName", "João", "opportunity", "Nova cotação atribuída.",
                        "customerName", "Maria", "customerPhone", "11999998888", "plate", "ABC1D23"),
                context(null));

        assertThat(html).contains("Operadora X").contains("Unidade Centro").contains("ABC1D23");
    }

    @Test
    void quotationDecisionCarriesTheTenantBrandAndTheUnitFooter() {
        String html = render("quotation-decision",
                Map.of("customerName", "Maria", "vehiclePlate", "ABC1D23",
                        "statusMessage", "Sua cotacao foi aprovada!"),
                context(null));

        assertThat(html).contains("Operadora X").contains("Unidade Centro").contains("ABC1D23")
                .contains("Sua cotacao foi aprovada!");
    }

    @Test
    void contractWelcomeCarriesTheContractNumberAndTheMonthlyFee() {
        String html = render("contract-welcome",
                Map.of("customerName", "Maria", "contractNumber", "2026-0001", "vehiclePlate", "ABC1D23",
                        "monthlyFee", "R$ 189,90", "statusMessage", "Seu contrato foi ativado."),
                context(null));

        assertThat(html).contains("Operadora X").contains("2026-0001").contains("R$ 189,90");
    }

    @Test
    void leadStatusSellerShowsTheTransition() {
        String html = render("lead-status-seller",
                Map.of("sellerName", "João", "customerName", "Maria Lead", "plate", "ABC1D23",
                        "oldStatus", "NOVO", "newStatus", "EM_CONTATO",
                        "statusMessage", "O lead mudou de status."),
                context(null));

        assertThat(html).contains("Operadora X").contains("Maria Lead").contains("NOVO").contains("EM_CONTATO");
    }

    /**
     * Um template, dois gatilhos: só a variável {@code tone} muda o fecho. É o que evita duas cópias
     * de HTML idêntico divergindo com o tempo.
     */
    @Test
    void paymentReminderChangesOnlyItsToneBetweenDueSoonAndOverdue() {
        Map<String, Object> base = Map.of("customerName", "Maria", "contractNumber", "2026-0001",
                "amount", "R$ 189,90", "dueDate", "01/09/2026");

        String dueSoon = render("payment-reminder",
                withTone(base, "due_soon", "Sua mensalidade vence em 01/09/2026."), context(null));
        String overdue = render("payment-reminder",
                withTone(base, "overdue", "Sua mensalidade venceu em 01/09/2026."), context(null));

        assertThat(dueSoon).contains("2026-0001").contains("R$ 189,90")
                .contains("Em caso de duvidas sobre o pagamento");
        assertThat(overdue).contains("Se o pagamento ja foi feito")
                .doesNotContain("Em caso de duvidas sobre o pagamento");
    }

    private Map<String, Object> withTone(Map<String, Object> base, String tone, String statusMessage) {
        Map<String, Object> vars = new java.util.HashMap<>(base);
        vars.put("tone", tone);
        vars.put("statusMessage", statusMessage);
        return vars;
    }

    /** Logo válido substitui o nome no cabeçalho; a sanitização já garantiu que é https. */
    @Test
    void rendersTheLogoWhenTheTenantHasAValidOne() {
        String html = render("sinistro-status",
                Map.of("customerName", "Maria", "claimNumber", "SIN-2026-0001", "statusMessage", "ok"),
                context("https://cdn.op.com.br/logo.png"));

        assertThat(html).contains("https://cdn.op.com.br/logo.png");
    }

    /** Cor inválida no banco não pode vazar para dentro do atributo style do e-mail. */
    @Test
    void injectedCssNeverReachesTheRenderedHtml() {
        NotificationContext malicious = new NotificationContext(UUID.randomUUID(), "Operadora X",
                null, "red; background:url(https://evil/x)", null, null,
                UUID.randomUUID(), "Unidade Centro", null, null, null, null, false);

        String html = render("sinistro-status",
                Map.of("customerName", "Maria", "claimNumber", "SIN-1", "statusMessage", "ok"), malicious);

        assertThat(html).doesNotContain("evil").contains(NotificationBranding.DEFAULT_PRIMARY_COLOR);
    }
}
