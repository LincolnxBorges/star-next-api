package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;

import java.util.Map;

/**
 * Redação das notificações de sinistro. Classe utilitária final, no padrão de {@code DataScopeSpecs}
 * e {@code Sanitizer}: sem estado, sem injeção, testável sem contexto.
 *
 * <p>Conhece apenas enums de domínio — nem repositório, nem entidade, nem canal.
 */
public final class SinistroMessages {

    private SinistroMessages() {}

    public static NotificationContent statusChange(String customerName, String claimNumber,
                                                   SinistroStatus newStatus) {
        String statusMessage = statusMessage(newStatus);
        return new NotificationContent(
                subject(newStatus),
                statusMessage,
                Map.of("customerName", customerName,
                        "claimNumber", claimNumber,
                        "statusMessage", statusMessage));
    }


    private static String subject(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro esta em analise";
            case APROVADO -> "Seu sinistro foi aprovado";
            case NEGADO -> "Atualizacao sobre seu sinistro";
            case PAGO -> "Pagamento do sinistro realizado";
            default -> "Atualizacao do sinistro";
        };
    }

    private static String statusMessage(SinistroStatus status) {
        return switch (status) {
            case EM_ANALISE -> "Seu sinistro foi recebido e esta em analise pela nossa equipe.";
            case APROVADO -> "Seu sinistro foi analisado e aprovado.";
            case NEGADO -> "Apos analise, seu sinistro nao foi aprovado. Entre em contato para mais detalhes.";
            case PAGO -> "O pagamento referente ao seu sinistro foi realizado.";
            default -> "O status do seu sinistro foi atualizado.";
        };
    }
}
