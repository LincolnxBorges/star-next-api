package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.contract.domain.enums.ContractStatus;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Redação das notificações de contrato. Ver {@link SinistroMessages} para o padrão. */
public final class ContractMessages {

    private ContractMessages() {}

    public static NotificationContent statusChange(String customerName, String contractNumber,
                                                   ContractStatus newStatus) {
        String firstName = QuotationMessages.firstName(customerName);
        String body = statusMessage(newStatus);

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", "CONTRATO " + statusLabel(newStatus));
        vars.put("statusIcon", newStatus == ContractStatus.ACTIVE
                ? EmailContent.ICON_DONE : EmailContent.ICON_ALERT);
        vars.put("statusAccent", accent(newStatus)[0]);
        vars.put("statusTint", accent(newStatus)[1]);
        vars.put("protocolLabel", "Contrato " + contractNumber);

        vars.put("headline", headline(firstName, newStatus));
        vars.put("intro", body);
        vars.put("rows", EmailContent.rows(EmailContent.row("Contrato", contractNumber)));
        vars.put("ctaLabel", "Falar com a minha unidade");
        vars.put("footnote", "Dúvidas? Fale com a sua unidade — os contatos estão no rodapé.");

        vars.put("customerName", customerName);
        vars.put("contractNumber", contractNumber);
        vars.put("statusMessage", body);

        return new NotificationContent(subject(newStatus), body, vars);
    }

    /**
     * Boas-vindas — o aviso de que o associado <b>está protegido</b>.
     *
     * <p>Existe porque o contrato nasce {@code ACTIVE} sem passar por {@code updateStatus}: o
     * {@code ContractStatusChangedEvent} nunca dispara na criação, e até aqui ninguém avisava o
     * associado de que a proteção começou. É o momento de maior expectativa da jornada dele.
     */
    public static NotificationContent welcome(String customerName, String contractNumber,
                                              String vehiclePlate, BigDecimal monthlyFee,
                                              OffsetDateTime startedAt) {
        String firstName = QuotationMessages.firstName(customerName);
        String body = "Seu contrato foi ativado e você já está protegido!";

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", "PROTEÇÃO ATIVA");
        vars.put("statusIcon", EmailContent.ICON_DONE);
        vars.put("statusAccent", EmailContent.SUCCESS[0]);
        vars.put("statusTint", EmailContent.SUCCESS[1]);
        vars.put("protocolLabel", "Contrato " + contractNumber);

        vars.put("headline", "Bem-vindo, " + firstName + "! 🎉");
        vars.put("intro", "Seu contrato foi ativado e a partir de agora o seu veículo está protegido. "
                + "Guarde o número do contrato: é por ele que a sua unidade localiza o seu cadastro "
                + "em qualquer atendimento.");

        vars.put("rows", EmailContent.rows(
                EmailContent.row("Contrato", contractNumber),
                EmailContent.row("Veículo", vehiclePlate),
                EmailContent.row("Início da proteção", EmailContent.date(startedAt)),
                EmailContent.highlight("Mensalidade", EmailContent.money(monthlyFee))));

        vars.put("stepsTitle", "Como acionar a sua proteção");
        vars.put("steps", List.of(
                EmailContent.step("Guarde este contrato.",
                        "O número acima identifica você em qualquer atendimento."),
                EmailContent.step("Em caso de sinistro, avise a sua unidade.",
                        "Quanto antes o evento for registrado, mais rápido é o atendimento."),
                EmailContent.step("Acompanhe os avisos.",
                        "Mensalidade, sinistro e mudanças no contrato chegam por e-mail.")));

        vars.put("ctaLabel", "Falar com a minha unidade");
        vars.put("footnote", "Dúvidas? Fale com a sua unidade — os contatos estão no rodapé.");

        vars.put("customerName", customerName);
        vars.put("contractNumber", contractNumber);
        vars.put("vehiclePlate", vehiclePlate);
        vars.put("monthlyFee", EmailContent.money(monthlyFee));
        vars.put("statusMessage", body);

        return new NotificationContent("Bem-vindo! Sua proteção está ativa", body, vars);
    }

    private static String subject(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato foi reativado";
            case SUSPENDED -> "Seu contrato foi suspenso";
            case CANCELLED -> "Seu contrato foi cancelado";
        };
    }

    private static String headline(String firstName, ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Boa notícia, " + firstName + "!";
            case SUSPENDED -> firstName + ", seu contrato foi suspenso.";
            case CANCELLED -> firstName + ", seu contrato foi cancelado.";
        };
    }

    private static String statusMessage(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "Seu contrato está ativo novamente e o seu veículo voltou a ficar protegido.";
            case SUSPENDED -> "Seu contrato foi suspenso temporariamente e a proteção está inativa "
                    + "durante esse período. Fale com a sua unidade para regularizar.";
            case CANCELLED -> "Seu contrato foi cancelado e a proteção foi encerrada. "
                    + "Se isso não era o esperado, entre em contato com a sua unidade.";
        };
    }

    private static String statusLabel(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> "ATIVO";
            case SUSPENDED -> "SUSPENSO";
            case CANCELLED -> "CANCELADO";
        };
    }

    private static String[] accent(ContractStatus status) {
        return switch (status) {
            case ACTIVE -> EmailContent.SUCCESS;
            case SUSPENDED -> EmailContent.WARNING;
            case CANCELLED -> EmailContent.DANGER;
        };
    }
}
