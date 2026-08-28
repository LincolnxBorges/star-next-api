package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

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

}
