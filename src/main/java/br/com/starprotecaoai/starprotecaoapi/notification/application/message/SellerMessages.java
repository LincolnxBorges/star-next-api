package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;

import java.util.HashMap;
import java.util.Map;

/**
 * Redação das notificações <b>internas</b>, endereçadas ao vendedor. Ver {@link SinistroMessages}.
 *
 * <p>Tom diferente do que vai ao associado de propósito: quem recebe é funcionário da operadora, no
 * meio do trabalho. O e-mail precisa dizer em uma linha o que apareceu e o que fazer — nada de
 * acolhimento ou explicação de produto.
 */
public final class SellerMessages {

    private SellerMessages() {}

    public static NotificationContent newOpportunity(String sellerName, String opportunity,
                                                     String customerName, String customerPhone,
                                                     String plate) {
        String seller = (sellerName != null && !sellerName.isBlank()) ? sellerName : "vendedor";
        String phone = (customerPhone != null && !customerPhone.isBlank()) ? customerPhone : null;

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", "NOVA OPORTUNIDADE");
        vars.put("statusIcon", EmailContent.ICON_OPEN);
        vars.put("statusAccent", EmailContent.INFO[0]);
        vars.put("statusTint", EmailContent.INFO[1]);
        vars.put("protocolLabel", plate != null ? "Placa " + plate : null);

        vars.put("headline", QuotationMessages.firstName(seller) + ", chegou um contato para você.");
        vars.put("intro", opportunity);
        vars.put("rows", EmailContent.rows(
                EmailContent.row("Cliente", customerName),
                EmailContent.row("Telefone", phone),
                EmailContent.row("Placa", plate)));
        vars.put("footnote", "Acesse o painel para ver os detalhes e dar andamento.");

        vars.put("sellerName", seller);
        vars.put("opportunity", opportunity);
        vars.put("customerName", customerName);
        vars.put("customerPhone", phone != null ? phone : "não informado");
        vars.put("plate", plate);

        return new NotificationContent("Nova oportunidade atribuída a você", opportunity, vars);
    }

    /**
     * Avisa o vendedor que o status de um lead <b>dele</b> mudou.
     *
     * <p>O valor real está em quando outra pessoa mexe: um MANAGER que descarta ou avança o lead de
     * alguém. Por isso o listener não notifica quando o autor é o próprio vendedor.
     */
    public static NotificationContent leadStatusChange(String sellerName, String customerName,
                                                       String plate, LeadStatus oldStatus,
                                                       LeadStatus newStatus) {
        String seller = (sellerName != null && !sellerName.isBlank()) ? sellerName : "vendedor";
        String body = String.format("O lead %s (placa %s) passou de %s para %s.",
                customerName, plate, EmailContent.humanize(oldStatus), EmailContent.humanize(newStatus));

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", "LEAD " + newStatus.name().replace('_', ' '));
        vars.put("statusIcon", newStatus == LeadStatus.CONVERTIDO
                ? EmailContent.ICON_DONE : EmailContent.ICON_OPEN);
        vars.put("statusAccent", accent(newStatus)[0]);
        vars.put("statusTint", accent(newStatus)[1]);
        vars.put("protocolLabel", plate != null ? "Placa " + plate : null);

        vars.put("headline", QuotationMessages.firstName(seller) + ", um lead seu mudou de status.");
        vars.put("intro", body);
        vars.put("rows", EmailContent.rows(
                EmailContent.row("Contato", customerName),
                EmailContent.row("Placa", plate),
                EmailContent.row("Status anterior", EmailContent.humanize(oldStatus)),
                EmailContent.highlight("Status atual", EmailContent.humanize(newStatus))));
        vars.put("footnote", "Acesse o painel para ver os detalhes e dar andamento.");

        vars.put("sellerName", seller);
        vars.put("customerName", customerName);
        vars.put("plate", plate);
        vars.put("oldStatus", oldStatus.name());
        vars.put("newStatus", newStatus.name());
        vars.put("statusMessage", body);

        return new NotificationContent("Atualização em um lead seu", body, vars);
    }

    private static String[] accent(LeadStatus status) {
        return switch (status) {
            case CONVERTIDO -> EmailContent.SUCCESS;
            case DESCARTADO -> EmailContent.DANGER;
            default -> EmailContent.INFO;
        };
    }
}
