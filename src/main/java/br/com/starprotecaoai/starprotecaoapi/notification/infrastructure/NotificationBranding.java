package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import java.util.HashMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Converte o {@link NotificationContext} nas variáveis que o layout de e-mail consome — <b>sanitizando</b>.
 *
 * <p>⚠️ Isto é correção de segurança, não escolha estética. {@code Tenant.primaryColor} e
 * {@code Tenant.logoUrl} vêm do banco e são concatenados dentro de um atributo {@code style} e de um
 * {@code src} num HTML enviado a terceiros. Sem validação, um valor como
 * {@code "red; background:url(https://evil/x)"} é CSS injection no e-mail que chega ao associado —
 * com a marca da operadora. Mesmo espírito do {@code stripHeaderUnsafe} do {@code EmailService}: o
 * Bean Validation do DTO é o portão, mas estes valores são <b>lidos do banco</b> e podem ter sido
 * gravados antes daquela regra existir.
 *
 * <p>A postura é allow-list, não escape: só passa o que casa exatamente com o formato esperado; o
 * resto vira default. Um logo descartado degrada o e-mail para o nome em texto — ninguém morre.
 */
public final class NotificationBranding {

    private NotificationBranding() {}

    /** Azul institucional que os três templates traziam hardcoded antes desta fase. */
    static final String DEFAULT_PRIMARY_COLOR = "#1a237e";

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    /**
     * Acrescenta as variáveis de marca às do gatilho.
     *
     * <p>Devolve um mapa novo: as {@code vars} chegam de {@code Map.of(...)} (imutável) e de payload
     * desserializado, e mutar o que veio do chamador é o tipo de surpresa que ninguém procura.
     */
    public static Map<String, Object> apply(Map<String, Object> vars, NotificationContext context) {
        Map<String, Object> enriched = new HashMap<>(vars == null ? Map.of() : vars);
        enriched.put("brandName", context.tenantName());
        enriched.put("brandPrimaryColor", safePrimaryColor(context.primaryColor()));
        enriched.put("brandLogoUrl", safeLogoUrl(context.logoUrl()));
        enriched.put("unitName", context.unitName());
        enriched.put("unitPhone", context.unitPhone());
        enriched.put("unitEmail", context.unitEmail());
        return enriched;
    }

    /** Só hexadecimal de 6 dígitos. Qualquer outra coisa é tratada como não configurada. */
    static String safePrimaryColor(String raw) {
        if (raw == null || !HEX_COLOR.matcher(raw.trim()).matches()) {
            return DEFAULT_PRIMARY_COLOR;
        }
        return raw.trim();
    }

    /**
     * Só {@code https://}. Descarta {@code javascript:}, {@code data:} e afins — e também
     * {@code http://}, que num e-mail vira aviso de conteúdo inseguro no cliente do destinatário.
     *
     * @return a URL, ou {@code null} para o template renderizar o nome do tenant em texto.
     */
    static String safeLogoUrl(String raw) {
        if (raw == null) {
            return null;
        }
        String trimmed = raw.trim();
        if (!trimmed.regionMatches(true, 0, "https://", 0, 8)) {
            return null;
        }
        // CR/LF/aspas dentro de um atributo HTML quebram o atributo e abrem outro. O Thymeleaf escapa
        // atributos, mas esta classe não depende disso: é a última linha antes do HTML.
        if (trimmed.matches(".*[\\p{Cntrl}\"'<>].*")) {
            return null;
        }
        return trimmed;
    }
}
