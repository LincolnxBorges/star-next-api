package br.com.starprotecaoai.starprotecaoapi.notification.application.message;

import java.math.BigDecimal;
import java.text.NumberFormat;
import java.time.OffsetDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Blocos de conteúdo do e-mail — linhas de dados, passos, formatação — compartilhados pelas classes
 * {@code *Messages}.
 *
 * <p>⚠️ <b>Tudo devolve {@code Map}, e não {@code record}.</b> Não é preguiça: as variáveis do
 * template são serializadas em JSON na coluna {@code payload} e desserializadas no retry, quando um
 * record voltaria como {@code LinkedHashMap}. O SpEL do Thymeleaf resolve {@code ${row.label}} num
 * Map (via {@code MapAccessor}), mas <b>não</b> num record — records expõem {@code label()}, e o SpEL
 * procura {@code getLabel()}. Usar Map dos dois lados faz a primeira tentativa e a reentrega
 * renderizarem exatamente igual; usar record faria o retry gerar um e-mail quebrado.
 *
 * <p>Valores monetários e datas são formatados <b>aqui</b>, no servidor, e não no template: o mesmo
 * texto vai para o e-mail e para o parâmetro do template HSM do WhatsApp, e formatar em dois lugares é
 * como eles divergem.
 */
public final class EmailContent {

    private EmailContent() {}

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd/MM/yyyy");
    private static final Locale BR = Locale.of("pt", "BR");

    // ---------- Paleta semântica ----------
    // A cor da FAIXA diz o que aconteceu; a cor da MARCA (brandPrimaryColor) diz quem enviou. Se a
    // faixa herdasse a marca, uma negativa de sinistro chegaria na mesma cor de uma aprovação.

    /** Aprovado, ativo, pago, boas-vindas. */
    public static final String[] SUCCESS = {"#15803D", "#F0FDF4"};
    /** Em andamento, informativo, aviso interno ao vendedor. */
    public static final String[] INFO = {"#1D4ED8", "#EFF6FF"};
    /** Atenção: a vencer, suspenso. */
    public static final String[] WARNING = {"#B45309", "#FFFBEB"};
    /** Negado, cancelado, vencido. */
    public static final String[] DANGER = {"#B91C1C", "#FEF2F2"};

    /** Marcadores da faixa de status. {@code ✓} para desfecho positivo, {@code ●} para em curso. */
    public static final String ICON_DONE = "✓";
    public static final String ICON_OPEN = "●";
    public static final String ICON_ALERT = "!";

    /** Linha simples: rótulo à esquerda, valor à direita. */
    public static Map<String, Object> row(String label, String value) {
        return row(label, value, null, false);
    }

    /** Linha com sufixo esmaecido ao lado do valor — {@code "R$ 189,90" + "/mês"}. */
    public static Map<String, Object> row(String label, String value, String suffix) {
        return row(label, value, suffix, false);
    }

    /** Linha destacada: o valor que importa ("para começar hoje", "valor aprovado"). */
    public static Map<String, Object> highlight(String label, String value) {
        return row(label, value, null, true);
    }

    private static Map<String, Object> row(String label, String value, String suffix, boolean highlight) {
        Map<String, Object> row = new LinkedHashMap<>();
        row.put("label", label);
        row.put("value", value);
        row.put("suffix", suffix);
        row.put("highlight", highlight);
        return row;
    }

    public static Map<String, Object> step(String title, String text) {
        Map<String, Object> step = new LinkedHashMap<>();
        step.put("title", title);
        step.put("text", text);
        return step;
    }

    /**
     * Descarta as linhas cujo valor não existe.
     *
     * <p>Campo nulo é comum ({@code participationQuota} é nulável, veículo pode não ter marca/modelo
     * resolvidos pelo FIPE) e uma linha "Participação de quota — —" no e-mail do associado é pior que
     * a ausência dela: parece defeito.
     */
    @SafeVarargs
    public static List<Map<String, Object>> rows(Map<String, Object>... rows) {
        List<Map<String, Object>> result = new ArrayList<>();
        for (Map<String, Object> row : rows) {
            if (row != null && row.get("value") != null && !String.valueOf(row.get("value")).isBlank()) {
                result.add(row);
            }
        }
        return result;
    }

    /**
     * {@code "R$ 189,90"}, ou {@code null} — que a {@link #rows} usa para omitir a linha.
     *
     * <p>O {@code NumberFormat} do pt-BR separa o símbolo do valor com <b>espaço não-quebrável</b>
     * (U+00A0), não com espaço comum. Normalizamos porque este mesmo texto viaja para três lugares
     * além do HTML: a coluna {@code body} que o histórico mostra, os parâmetros do template HSM
     * enviados à Meta, e os logs. Um caractere invisível nesses três é a causa clássica de "o valor
     * está lá mas a busca não acha".
     */
    public static String money(BigDecimal value) {
        return value == null ? null : NumberFormat.getCurrencyInstance(BR).format(value)
                .replace('\u00A0', ' ');
    }

    /** {@code "05/08/2026"}, ou {@code null}. */
    public static String date(OffsetDateTime value) {
        return value == null ? null : DATE.format(value);
    }

    /** {@code "Honda Civic EXL 2021 · RKA2B47"}, tolerando a ausência de qualquer uma das partes. */
    public static String vehicleLine(String description, String plate) {
        if (description == null || description.isBlank()) {
            return plate;
        }
        return (plate == null || plate.isBlank()) ? description : description + " · " + plate;
    }

    /** Enum de domínio para texto legível: {@code PERDA_TOTAL} → {@code "Perda total"}. */
    public static String humanize(Enum<?> value) {
        if (value == null) {
            return null;
        }
        String words = value.name().toLowerCase(BR).replace('_', ' ');
        return words.substring(0, 1).toUpperCase(BR) + words.substring(1);
    }
}
