package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.Map;

/** Redação das notificações de cotação ao associado. Ver {@link SinistroMessages} para o padrão. */
public final class QuotationMessages {

    private QuotationMessages() {}

    /**
     * Aviso de cotação aprovada ou rejeitada.
     *
     * <p>⚠️ O {@code rejectionReason} da {@code Quotation} <b>não</b> entra aqui. Ele existe na
     * entidade, mas é texto interno do vendedor ("cliente sumiu", "placa suspeita") — mandá-lo ao
     * associado seria vazar nota de CRM. A mensagem é genérica e convida a falar com a unidade, cujo
     * telefone o rodapé já traz. Se um dia quiserem dar o motivo, o caminho é um campo <b>separado</b>
     * no evento, escrito para o associado.
     */
    public static NotificationContent decision(String customerName, String vehiclePlate,
                                               String vehicleDescription, QuotationStatus newStatus,
                                               BigDecimal monthlyFee, BigDecimal adhesionFeeDiscounted,
                                               BigDecimal participationAmount, BigDecimal participationRate,
                                               OffsetDateTime expiresAt, String sellerName) {
        boolean approved = newStatus == QuotationStatus.APPROVED;
        String firstName = firstName(customerName);
        String vehicle = EmailContent.vehicleLine(vehicleDescription, vehiclePlate);

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", approved ? "COTAÇÃO APROVADA" : "COTAÇÃO NÃO APROVADA");
        vars.put("statusIcon", approved ? EmailContent.ICON_DONE : EmailContent.ICON_ALERT);
        vars.put("statusAccent", approved ? EmailContent.SUCCESS[0] : EmailContent.WARNING[0]);
        vars.put("statusTint", approved ? EmailContent.SUCCESS[1] : EmailContent.WARNING[1]);
        vars.put("protocolLabel", vehiclePlate != null ? "Placa " + vehiclePlate : null);

        vars.put("headline", approved ? "Boa notícia, " + firstName + "! 🎉" : firstName + ", sobre a sua cotação");
        vars.put("intro", intro(approved, vehicle));

        if (approved) {
            // A adesão com desconto é o que ele paga de fato; mostrar o valor cheio ao lado viraria
            // comparação de preço no e-mail — é o vendedor quem conduz isso. Aqui vai só o que será
            // cobrado. Sem adesão, a linha e o destaque somem (rows descarta valor nulo).
            vars.put("rows", EmailContent.rows(
                    EmailContent.row("Adesão", EmailContent.money(adhesionFeeDiscounted)),
                    EmailContent.row("Mensalidade", EmailContent.money(monthlyFee), "/mês"),
                    EmailContent.row("Participação em caso de sinistro",
                            participation(participationAmount, participationRate)),
                    EmailContent.highlight("Para começar hoje", EmailContent.money(adhesionFeeDiscounted))));
            vars.put("ctaLabel", "Falar com a minha unidade");
        }

        vars.put("footnote", footnote(approved, expiresAt, sellerName));

        String body = approved
                ? (adhesionFeeDiscounted != null
                        ? "Sua cotação foi aprovada. Adesão " + EmailContent.money(adhesionFeeDiscounted)
                                + " e mensalidade " + EmailContent.money(monthlyFee) + "."
                        : "Sua cotação foi aprovada. Mensalidade " + EmailContent.money(monthlyFee) + ".")
                : "Não foi possível seguir com a sua cotação neste momento. Fale com a sua unidade.";
        vars.put("statusMessage", body);

        return new NotificationContent(
                approved ? "Sua cotação foi aprovada" : "Atualização sobre a sua cotação", body, vars);
    }

    /**
     * {@code "2% da FIPE (≈ R$ 802,18)"}. O valor é estimativa: a participação é cobrada sobre a FIPE da
     * data do sinistro, não da cotação. Sem taxa (cotação anterior à V58), só o valor.
     */
    private static String participation(BigDecimal amount, BigDecimal rate) {
        String money = EmailContent.money(amount);
        if (money == null || rate == null) {
            return money;
        }
        String percent = rate.stripTrailingZeros().toPlainString().replace('.', ',');
        return percent + "% da FIPE (≈ " + money + ")";
    }

    private static String intro(boolean approved, String vehicle) {
        if (!approved) {
            return "Não foi possível seguir com a sua cotação neste momento. "
                    + "Isso não encerra o assunto — fale com a sua unidade para entender as alternativas "
                    + "disponíveis para o seu veículo.";
        }
        String subject = (vehicle == null || vehicle.isBlank())
                ? "Sua cotação foi aprovada"
                : "Sua cotação para o <strong>" + vehicle + "</strong> foi aprovada";
        return subject + ". Abaixo estão os valores da sua proteção.";
    }

    private static String footnote(boolean approved, OffsetDateTime expiresAt, String sellerName) {
        if (!approved) {
            return null;
        }
        String validity = expiresAt != null ? "Cotação válida até " + EmailContent.date(expiresAt) + "." : null;
        String consultant = (sellerName != null && !sellerName.isBlank())
                ? "Ficou com dúvida? Fale com seu consultor " + sellerName + "."
                : "Ficou com dúvida? Fale com a sua unidade.";
        return validity == null ? consultant : validity + " " + consultant;
    }

    /** O e-mail fala com uma pessoa, não com um cadastro: "Ricardo", não "Ricardo Alves de Souza". */
    static String firstName(String fullName) {
        if (fullName == null || fullName.isBlank()) {
            return "tudo bem";
        }
        return fullName.trim().split("\\s+")[0];
    }
}
