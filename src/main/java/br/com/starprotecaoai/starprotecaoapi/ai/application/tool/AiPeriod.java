package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.text.Normalizer;
import java.time.LocalDate;
import java.time.OffsetDateTime;
import java.time.YearMonth;
import java.time.ZoneId;

/**
 * Período de negócio para as tools, resolvido em janela meio-aberta {@code [start, end)} no fuso de negócio.
 * O parse é TOLERANTE (o modelo tende a mandar variações: "mês", "mensal", "este mês", "month", ...) para
 * reduzir a chance de cair no fallback — o smoke real mostrou o Claude mandando um valor não-canônico.
 */
public enum AiPeriod {
    HOJE("hoje"),
    SEMANA("semana"),
    MES("mes");

    private final String label;

    AiPeriod(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Valores aceitos, para anunciar na descrição do param ao modelo. */
    public static final String ACCEPTED = "hoje | semana | mes";

    public static AiPeriod parse(String raw, AiPeriod fallback) {
        if (raw == null || raw.isBlank()) {
            return fallback;
        }
        String n = Normalizer.normalize(raw.trim().toLowerCase(), Normalizer.Form.NFD)
                .replaceAll("\\p{M}", ""); // remove acentos: "mês" → "mes"
        if (n.contains("hoje") || n.contains("today")) {
            return HOJE;
        }
        // "mes" com borda de palavra para NÃO casar dentro de "trimestre"/"semestre"/"bimestre".
        if (n.matches(".*\\bmes\\b.*") || n.contains("mensal") || n.contains("month")) {
            return MES;
        }
        if (n.contains("semana") || n.contains("week")) {
            return SEMANA;
        }
        return fallback;
    }

    public OffsetDateTime start(ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        return switch (this) {
            case HOJE -> today.atStartOfDay(zone).toOffsetDateTime();
            case SEMANA -> today.minusDays(6).atStartOfDay(zone).toOffsetDateTime();
            case MES -> YearMonth.now(zone).atDay(1).atStartOfDay(zone).toOffsetDateTime();
        };
    }

    public OffsetDateTime end(ZoneId zone) {
        LocalDate today = LocalDate.now(zone);
        return switch (this) {
            case HOJE, SEMANA -> today.plusDays(1).atStartOfDay(zone).toOffsetDateTime();
            case MES -> YearMonth.now(zone).plusMonths(1).atDay(1).atStartOfDay(zone).toOffsetDateTime();
        };
    }
}
