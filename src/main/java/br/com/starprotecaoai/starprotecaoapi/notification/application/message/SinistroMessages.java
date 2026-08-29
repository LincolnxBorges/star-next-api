package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroType;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Redação das notificações de sinistro. Classe utilitária final, no padrão de {@code DataScopeSpecs}
 * e {@code Sanitizer}: sem estado, sem injeção, testável sem contexto.
 *
 * <p>Conhece apenas enums de domínio — nem repositório, nem entidade, nem canal.
 *
 * <p>O tom aqui é diferente do resto do módulo <b>de propósito</b>. Quem abre um sinistro acabou de
 * bater o carro, ter o carro roubado ou pior. Um "o status do seu sinistro foi atualizado" nesse
 * momento é frio e inútil: a pessoa precisa saber o que já está acontecendo, o que vai ser pedido a
 * ela e quando terá resposta.
 */
public final class SinistroMessages {

    private SinistroMessages() {}

    public static NotificationContent statusChange(String customerName, String claimNumber,
                                                   SinistroStatus newStatus, SinistroType type,
                                                   OffsetDateTime occurredAt, String vehicleDescription,
                                                   String vehiclePlate, BigDecimal estimatedAmount,
                                                   BigDecimal approvedAmount, String denialReason) {
        String firstName = QuotationMessages.firstName(customerName);
        String body = statusMessage(newStatus);

        Map<String, Object> vars = new HashMap<>();
        vars.put("statusLabel", "SINISTRO " + statusLabel(newStatus));
        vars.put("statusIcon", icon(newStatus));
        vars.put("statusAccent", accent(newStatus)[0]);
        vars.put("statusTint", accent(newStatus)[1]);
        vars.put("protocolLabel", "Protocolo #" + claimNumber);

        vars.put("headline", headline(firstName, newStatus));
        vars.put("intro", body);

        vars.put("rows", EmailContent.rows(
                EmailContent.row("Protocolo", "#" + claimNumber),
                EmailContent.row("Tipo de evento", typeLabel(type)),
                EmailContent.row("Data do evento", EmailContent.date(occurredAt)),
                EmailContent.row("Veículo", EmailContent.vehicleLine(vehicleDescription, vehiclePlate)),
                // Só aparece quando existe: estimado some depois da análise, aprovado só existe a
                // partir de APROVADO. EmailContent.rows descarta as linhas sem valor.
                newStatus == SinistroStatus.ABERTO || newStatus == SinistroStatus.EM_ANALISE
                        ? EmailContent.row("Valor estimado", EmailContent.money(estimatedAmount))
                        : null,
                approvedAmount != null
                        ? EmailContent.highlight("Valor aprovado", EmailContent.money(approvedAmount))
                        : null));

        if (newStatus == SinistroStatus.ABERTO) {
            vars.put("stepsTitle", "O que acontece agora");
            vars.put("steps", List.of(
                    EmailContent.step("Análise iniciada em até 24h.",
                            "Um regulador vai revisar seu contrato e a cobertura do evento."),
                    EmailContent.step("Envio de documentos.",
                            "Para agilizar, já pode separar os itens abaixo."),
                    EmailContent.step("Acompanhamento.",
                            "Você recebe um aviso a cada mudança de etapa (análise, aprovação e pagamento).")));
            vars.put("checklistTitle", "Documentos que vamos precisar");
            vars.put("checklist", List.of(
                    "Boletim de ocorrência (se houver)",
                    "Fotos do veículo e dos danos",
                    "CNH do condutor no momento do evento",
                    "Laudo ou orçamento da oficina (se já tiver)"));
        }

        // ⚠️ Diferente do rejectionReason da cotação, o denialReason É voltado ao associado: negar um
        // sinistro sem dizer por quê é o tipo de silêncio que vira reclamação e processo.
        if (newStatus == SinistroStatus.NEGADO && denialReason != null && !denialReason.isBlank()) {
            vars.put("footnote", "Motivo: " + denialReason);
        } else {
            vars.put("footnote", "Dúvidas sobre o andamento? Fale com a sua unidade — os contatos estão no rodapé.");
        }

        vars.put("customerName", customerName);
        vars.put("claimNumber", claimNumber);
        vars.put("statusMessage", body);
        vars.put("ctaLabel", "Falar com a minha unidade");

        return new NotificationContent(subject(newStatus, claimNumber), body, vars);
    }

    /**
     * Rótulo do tipo de evento, escrito para o associado.
     *
     * <p>Switch explícito, e não {@code EmailContent.humanize}: as constantes do enum são ASCII
     * ({@code COLISAO}, {@code INCENDIO}) e a humanização genérica devolveria "Colisao" e "Incendio".
     * Erro de acentuação num e-mail que leva a marca do cliente é exatamente o tipo de detalhe que
     * ninguém reporta e todo mundo nota.
     */
    private static String typeLabel(SinistroType type) {
        if (type == null) {
            return null;
        }
        return switch (type) {
            case ROUBO -> "Roubo";
            case FURTO -> "Furto";
            case COLISAO -> "Colisão";
            case PERDA_TOTAL -> "Perda total";
            case INCENDIO -> "Incêndio";
            case ALAGAMENTO -> "Alagamento";
            case OUTROS -> "Outros";
        };
    }

    private static String subject(SinistroStatus status, String claimNumber) {
        String prefix = switch (status) {
            case EM_ANALISE -> "Seu sinistro está em análise";
            case APROVADO -> "Seu sinistro foi aprovado";
            case NEGADO -> "Atualização sobre o seu sinistro";
            case PAGO -> "Pagamento do sinistro realizado";
            default -> "Recebemos o seu sinistro";
        };
        return prefix + " · #" + claimNumber;
    }

    private static String headline(String firstName, SinistroStatus status) {
        return switch (status) {
            case ABERTO -> firstName + ", estamos com você.";
            case EM_ANALISE -> firstName + ", seu sinistro está em análise.";
            case APROVADO -> "Boa notícia, " + firstName + "!";
            case NEGADO -> firstName + ", sobre o seu sinistro.";
            case PAGO -> firstName + ", o pagamento foi realizado.";
        };
    }

    private static String statusMessage(SinistroStatus status) {
        return switch (status) {
            case ABERTO -> "Recebemos a abertura do seu sinistro e já iniciamos o atendimento. "
                    + "Sabemos que este é um momento delicado — nossa equipe vai conduzir cada etapa "
                    + "com você e manter você informado até a conclusão.";
            case EM_ANALISE -> "Seu sinistro está sendo analisado pela nossa equipe de regulação. "
                    + "Assim que houver uma decisão, você será avisado por aqui.";
            case APROVADO -> "Seu sinistro foi analisado e aprovado. "
                    + "O próximo passo é o pagamento, e você será avisado quando ele for realizado.";
            case NEGADO -> "Após a análise, seu sinistro não pôde ser aprovado. "
                    + "Entre em contato com a sua unidade para entender os detalhes e as alternativas.";
            case PAGO -> "O pagamento referente ao seu sinistro foi realizado. "
                    + "Qualquer dúvida sobre valores ou prazos, fale com a sua unidade.";
        };
    }

    private static String statusLabel(SinistroStatus status) {
        return switch (status) {
            case ABERTO -> "ABERTO";
            case EM_ANALISE -> "EM ANÁLISE";
            case APROVADO -> "APROVADO";
            case NEGADO -> "NÃO APROVADO";
            case PAGO -> "PAGO";
        };
    }

    private static String icon(SinistroStatus status) {
        return switch (status) {
            case APROVADO, PAGO -> EmailContent.ICON_DONE;
            case NEGADO -> EmailContent.ICON_ALERT;
            default -> EmailContent.ICON_OPEN;
        };
    }

    private static String[] accent(SinistroStatus status) {
        return switch (status) {
            case APROVADO, PAGO -> EmailContent.SUCCESS;
            case NEGADO -> EmailContent.DANGER;
            default -> EmailContent.INFO;
        };
    }
}
