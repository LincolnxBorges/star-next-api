package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.LeadStatus;

import java.util.HashMap;
import java.util.Map;

/** Redação das notificações internas, endereçadas ao vendedor. Ver {@link SinistroMessages}. */
public final class SellerMessages {

    private SellerMessages() {}

    public static NotificationContent newOpportunity(String sellerName, String opportunity,
                                                     String customerName, String customerPhone,
                                                     String plate) {
        Map<String, Object> vars = new HashMap<>();
        vars.put("sellerName", sellerName != null ? sellerName : "vendedor");
        vars.put("opportunity", opportunity);
        vars.put("customerName", customerName);
        vars.put("customerPhone", customerPhone != null ? customerPhone : "não informado");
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
        String body = String.format("O lead %s (placa %s) passou de %s para %s.",
                customerName, plate, oldStatus, newStatus);

        Map<String, Object> vars = new HashMap<>();
        vars.put("sellerName", sellerName != null ? sellerName : "vendedor");
        vars.put("customerName", customerName);
        vars.put("plate", plate);
        vars.put("oldStatus", oldStatus.name());
        vars.put("newStatus", newStatus.name());
        vars.put("statusMessage", body);

        return new NotificationContent("Atualização em um lead seu", body, vars);
    }

}
