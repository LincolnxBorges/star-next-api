package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.util.HashMap;
import java.util.Locale;
import java.util.Map;

/** Redação das notificações de contrato. Ver {@link SinistroMessages} para o padrão. */
public final class ContractMessages {

    private ContractMessages() {}

    public static NotificationContent statusChange(String customerName, String contractNumber,
                                                   ContractStatus newStatus) {
        String statusMessage = statusMessage(newStatus);
        return new NotificationContent(
                subject(newStatus),
                statusMessage,
                Map.of("customerName", customerName,
                        "contractNumber", contractNumber,
                        "statusMessage", statusMessage));
    }


    /**
     * Boas-vindas — o aviso de que o associado <b>está protegido</b>.
     *
     * <p>Existe porque o contrato nasce {@code ACTIVE} sem passar por {@code updateStatus}: o
     * {@code ContractStatusChangedEvent} nunca dispara na criação, e até aqui ninguém avisava o
     * associado de que a proteção começou. É o momento de maior expectativa da jornada dele.
     */
    public static NotificationContent welcome(String customerName, String contractNumber,
                                              String vehiclePlate, BigDecimal monthlyFee) {
        String body = "Seu contrato foi ativado e voce ja esta protegido!";

        Map<String, Object> vars = new HashMap<>();
        vars.put("customerName", customerName);
        vars.put("contractNumber", contractNumber);
        vars.put("vehiclePlate", vehiclePlate);
        vars.put("monthlyFee", formatCurrency(monthlyFee));
        vars.put("statusMessage", body);

        return new NotificationContent("Bem-vindo! Sua protecao esta ativa", body, vars);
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

    private static String subject(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado";
            case SUSPENDED -> "Seu contrato foi suspenso";
            case CANCELLED -> "Seu contrato foi cancelado";
        };
    }

    private static String statusMessage(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi ativado com sucesso. Voce ja esta protegido!";
            case SUSPENDED -> "Seu contrato foi suspenso temporariamente. Entre em contato para mais informacoes.";
            case CANCELLED -> "Seu contrato foi cancelado. Entre em contato caso tenha duvidas.";
        };
    }
}
