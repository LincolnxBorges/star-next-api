package br.com.starprotecaoai.starprotecaoapi.notification.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.notification.domain.enums.NotificationType;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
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

    /** Cinza neutro para a faixa de status quando o tom não foi informado. */
    static final String DEFAULT_TINT = "#F3F4F6";

    private static final Pattern HEX_COLOR = Pattern.compile("^#[0-9A-Fa-f]{6}$");

    /**
     * Acrescenta as variáveis de marca às do gatilho.
     *
     * <p>Devolve um mapa novo: as {@code vars} chegam de {@code Map.of(...)} (imutável) e de payload
     * desserializado, e mutar o que veio do chamador é o tipo de surpresa que ninguém procura.
     */
    public static Map<String, Object> apply(Map<String, Object> vars, NotificationContext context,
                                            NotificationType type, String publicBaseUrl) {
        Map<String, Object> enriched = new HashMap<>(vars == null ? Map.of() : vars);
        enriched.put("brandName", context.tenantName());
        enriched.put("brandPrimaryColor", safePrimaryColor(context.primaryColor()));
        enriched.put("brandLogoUrl", safeLogoUrl(context.logoUrl()));
        enriched.put("unitName", context.unitName());
        enriched.put("unitPhone", context.unitPhone());
        enriched.put("unitEmail", context.unitEmail());

        enriched.put("footerAddressLine", joinDot(context.postalAddress(), cnpjLine(context.tenantCnpj())));
        enriched.put("footerContactLine", joinDot(context.unitEmail(), context.unitPhone()));
        enriched.put("legalNote", legalNote(context, type));
        enriched.put("unsubscribeUrl", unsubscribeUrl(publicBaseUrl, asString(enriched.get("unsubscribeToken")), type));

        // A cor da faixa de status vem das classes *Messages (nossas constantes), não do banco — mas
        // passa pelo mesmo validador do brandPrimaryColor porque termina no mesmo lugar: dentro de um
        // atributo style. Validar só a origem "suspeita" é como uma sanitização deixa de valer quando
        // alguém acrescenta um caminho novo.
        enriched.put("statusAccent", safePrimaryColor(asString(enriched.get("statusAccent"))));
        enriched.put("statusTint", safeTint(asString(enriched.get("statusTint"))));

        // CTA: link direto de WhatsApp para a unidade, montado do telefone que ela já tem cadastrado.
        // Sem telefone, `ctaUrl` fica nulo e o fragmento não renderiza botão nenhum — botão que não
        // leva a lugar nenhum é pior que a ausência dele.
        enriched.put("ctaUrl", whatsAppUrl(context.unitPhone()));
        return enriched;
    }

    /**
     * Por que o link é {@code wa.me} e não um deep link do painel: <b>não existe área do associado</b>.
     * O funil público é anônimo e o painel é da operadora. Mandar o associado para uma URL onde ele não
     * tem conta seria uma promessa falsa; o telefone da unidade é o canal que de fato existe.
     */
    static String whatsAppUrl(String unitPhone) {
        return PhoneNumbers.toE164Br(unitPhone).map(phone -> "https://wa.me/" + phone).orElse(null);
    }

    /**
     * A nota de rodapé que explica <b>por que</b> a pessoa recebeu o e-mail.
     */
    private static String legalNote(NotificationContext context, NotificationType type) {
        if (type == null || type.audience() == NotificationType.Audience.SELLER) {
            // Destinatário interno: é comunicação de trabalho, não mensagem a consumidor.
            return null;
        }
        return "Você recebeu este e-mail porque possui um cadastro ativo com a "
                + context.tenantName() + ".";
    }

    /**
     * O link "Descadastrar" do rodapé (V55).
     *
     * <p>Aponta para esta API, e não para o painel, pela mesma razão de {@link #whatsAppUrl}: <b>não
     * existe área do associado</b>. A página de confirmação é servida pelo próprio backend.
     *
     * <p>Devolve {@code null} — e o template não renderiza link nenhum — em três casos, todos
     * deliberados:
     * <ul>
     *   <li><b>destinatário interno</b> ({@code SELLER}): vendedor desliga canal no cadastro dele, não
     *       por link anônimo em e-mail, e um "Descadastrar" ali seria um jeito de terceiros silenciarem
     *       as notificações de trabalho de outra pessoa;</li>
     *   <li><b>sem token</b>: notificação enfileirada antes da V55, reentregue depois dela;</li>
     *   <li><b>sem {@code publicBaseUrl} configurado</b>: melhor não oferecer o controle do que
     *       oferecer um que erra o alvo — ver {@code NotificationConfig#publicBaseUrl}.</li>
     * </ul>
     */
    static String unsubscribeUrl(String publicBaseUrl, String token, NotificationType type) {
        if (type == null || type.audience() == NotificationType.Audience.SELLER) {
            return null;
        }
        if (publicBaseUrl == null || publicBaseUrl.isBlank() || token == null || token.isBlank()) {
            return null;
        }
        // O token vem do banco como UUID, mas chega aqui como String depois da ida e volta ao JSON do
        // payload. Reparsear é o que garante que só um UUID entre na URL: é a mesma postura allow-list
        // do resto desta classe — o valor termina dentro de um href num HTML enviado a terceiros.
        try {
            UUID.fromString(token.trim());
        } catch (IllegalArgumentException e) {
            return null;
        }
        String base = publicBaseUrl.trim();
        while (base.endsWith("/")) {
            base = base.substring(0, base.length() - 1);
        }
        return base + "/api/v1/public/notificacoes/descadastrar/" + token.trim();
    }

    private static String cnpjLine(String cnpj) {
        return (cnpj == null || cnpj.isBlank()) ? null : "CNPJ " + cnpj.trim();
    }

    private static String joinDot(String left, String right) {
        boolean hasLeft = left != null && !left.isBlank();
        boolean hasRight = right != null && !right.isBlank();
        if (hasLeft && hasRight) {
            return left.trim() + " · " + right.trim();
        }
        if (hasLeft) {
            return left.trim();
        }
        return hasRight ? right.trim() : null;
    }

    private static String asString(Object value) {
        return value == null ? null : String.valueOf(value);
    }

    /** Fundo da faixa: mesmo formato hexadecimal, mas o default é um cinza neutro, não o azul da marca. */
    static String safeTint(String raw) {
        if (raw == null || !HEX_COLOR.matcher(raw.trim()).matches()) {
            return DEFAULT_TINT;
        }
        return raw.trim();
    }

    /** Só hexadecimal de 6 dígitos. Qualquer outra coisa é tratada como não configurada. */
    public static String safePrimaryColor(String raw) {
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
    public static String safeLogoUrl(String raw) {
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
