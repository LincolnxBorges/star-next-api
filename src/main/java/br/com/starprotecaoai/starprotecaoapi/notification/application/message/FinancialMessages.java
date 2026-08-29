package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

/**
 * Redação das cobranças ao associado. Ver {@link SinistroMessages} para o padrão.
 *
 * <p>Os dois casos compartilham o template {@code payment-reminder}: a estrutura é idêntica e o que
 * muda — cor da faixa, título, ressalva — chega pronto nas variáveis. São dois {@code NotificationType}
 * porque o filtro do histórico precisa separá-los; um template só porque duplicar HTML é como ele
 * diverge.
 */
public final class FinancialMessages {

    private FinancialMessages() {}

    public static NotificationContent dueSoon(String customerName, String contractNumber,
                                              BigDecimal amount, OffsetDateTime dueDate) {
        String body = "Sua mensalidade de " + EmailContent.money(amount)
                + " vence em " + EmailContent.date(dueDate) + ".";

        Map<String, Object> vars = base(customerName, contractNumber, amount, dueDate, body);
        vars.put("statusLabel", "MENSALIDADE A VENCER");
        vars.put("statusIcon", EmailContent.ICON_OPEN);
        vars.put("statusAccent", EmailContent.WARNING[0]);
        vars.put("statusTint", EmailContent.WARNING[1]);
        vars.put("headline", QuotationMessages.firstName(customerName) + ", sua mensalidade vence em breve.");
        vars.put("intro", "Este é um lembrete para manter a sua proteção ativa sem interrupção. "
                + "Abaixo estão os dados da mensalidade.");
        vars.put("footnote", "Já pagou? Desconsidere este aviso — os sistemas podem levar algumas horas para atualizar.");
        vars.put("tone", "due_soon");

        return new NotificationContent("Sua mensalidade vence em breve", body, vars);
    }

    public static NotificationContent overdue(String customerName, String contractNumber,
                                              BigDecimal amount, OffsetDateTime dueDate) {
        String body = "Sua mensalidade de " + EmailContent.money(amount) + " venceu em "
                + EmailContent.date(dueDate) + " e consta em aberto.";

        Map<String, Object> vars = base(customerName, contractNumber, amount, dueDate, body);
        vars.put("statusLabel", "MENSALIDADE EM ABERTO");
        vars.put("statusIcon", EmailContent.ICON_ALERT);
        vars.put("statusAccent", EmailContent.DANGER[0]);
        vars.put("statusTint", EmailContent.DANGER[1]);
        vars.put("headline", QuotationMessages.firstName(customerName) + ", sua mensalidade está em aberto.");
        vars.put("intro", "Identificamos uma mensalidade vencida no seu contrato. "
                + "Regularize para manter a sua proteção ativa.");
        vars.put("footnote", "Se o pagamento já foi feito, desconsidere este aviso e fale com a sua "
                + "unidade para atualizarmos o registro.");
        vars.put("tone", "overdue");

        return new NotificationContent("Sua mensalidade está em aberto", body, vars);
    }

    private static Map<String, Object> base(String customerName, String contractNumber,
                                            BigDecimal amount, OffsetDateTime dueDate, String body) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("protocolLabel", "Contrato " + contractNumber);
        vars.put("rows", EmailContent.rows(
                EmailContent.row("Contrato", contractNumber),
                EmailContent.row("Vencimento", EmailContent.date(dueDate)),
                EmailContent.highlight("Valor", EmailContent.money(amount))));
        vars.put("ctaLabel", "Falar com a minha unidade");

        vars.put("customerName", customerName);
        vars.put("contractNumber", contractNumber);
        vars.put("amount", EmailContent.money(amount));
        vars.put("dueDate", EmailContent.date(dueDate));
        vars.put("statusMessage", body);
        return vars;
    }
}
