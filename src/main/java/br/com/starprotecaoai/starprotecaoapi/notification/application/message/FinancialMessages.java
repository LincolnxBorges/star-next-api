package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/**
 * Redação das cobranças ao associado. Ver {@link SinistroMessages} para o padrão.
 *
 * <p>Os dois casos compartilham o template {@code payment-reminder} e se distinguem pela variável
 * {@code tone}: o layout é idêntico e só o texto muda. São dois {@code NotificationType} porque o
 * filtro do histórico precisa separá-los; um template só porque duplicar HTML é como ele diverge.
 */
public final class FinancialMessages {

    private FinancialMessages() {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");

    public static NotificationContent dueSoon(String customerName, String contractNumber,
                                              BigDecimal amount, OffsetDateTime dueDate) {
        String body = String.format("Sua mensalidade de %s vence em %s.",
                formatCurrency(amount), DATE.format(dueDate));
        return new NotificationContent("Sua mensalidade vence em breve", body,
                vars(customerName, contractNumber, amount, dueDate, "due_soon", body));
    }

    public static NotificationContent overdue(String customerName, String contractNumber,
                                              BigDecimal amount, OffsetDateTime dueDate) {
        String body = String.format(
                "Sua mensalidade de %s venceu em %s e consta em aberto. Regularize para manter a sua protecao ativa.",
                formatCurrency(amount), DATE.format(dueDate));
        return new NotificationContent("Sua mensalidade esta em aberto", body,
                vars(customerName, contractNumber, amount, dueDate, "overdue", body));
    }

    private static Map<String, Object> vars(String customerName, String contractNumber, BigDecimal amount,
                                            OffsetDateTime dueDate, String tone, String body) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("customerName", customerName);
        vars.put("contractNumber", contractNumber);
        vars.put("amount", formatCurrency(amount));
        vars.put("dueDate", DATE.format(dueDate));
        vars.put("tone", tone);
        vars.put("statusMessage", body);
        return vars;
    }

    /**
     * Formatação no servidor, e não no template: o valor precisa sair igual no e-mail e no parâmetro
     * do template HSM do WhatsApp, e duplicar a formatação em dois lugares é como elas divergem.
     */
    private static String formatCurrency(BigDecimal value) {
        if (value == null) {
            return null;
        }
        return NumberFormat.getCurrencyInstance(Locale.of("pt", "BR")).format(value);
    }
}
