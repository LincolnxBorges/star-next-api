package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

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
     * telefone o rodapé branded já traz. Se um dia quiserem dar o motivo, o caminho é um campo
     * <b>separado</b> no evento, escrito para o associado.
     */
    public static NotificationContent decision(String customerName, String vehiclePlate,
                                               QuotationStatus newStatus) {
        String statusMessage = statusMessage(newStatus);
        return new NotificationContent(
                subject(newStatus),
                statusMessage,
                Map.of("customerName", customerName,
                        "vehiclePlate", vehiclePlate,
                        "statusMessage", statusMessage));
    }

    private static String subject(QuotationStatus status) {
        return switch (status) {
            case APPROVED -> "Sua cotacao foi aprovada";
            case REJECTED -> "Atualizacao sobre sua cotacao";
            default -> "Atualizacao da cotacao";
        };
    }

    private static String statusMessage(QuotationStatus status) {
        return switch (status) {
            case APPROVED -> "Sua cotacao foi aprovada! Fale com a sua unidade para concluir a adesao "
                    + "e ativar a sua protecao.";
            case REJECTED -> "Nao foi possivel seguir com a sua cotacao neste momento. "
                    + "Entre em contato com a sua unidade para entender as alternativas.";
            default -> "O status da sua cotacao foi atualizado.";
        };
    }
}
