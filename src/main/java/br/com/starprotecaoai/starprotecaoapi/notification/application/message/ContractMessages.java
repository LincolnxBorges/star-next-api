package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;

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
