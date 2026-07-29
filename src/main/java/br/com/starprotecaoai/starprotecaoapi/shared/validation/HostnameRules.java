package br.com.starprotecaoai.starprotecaoapi.shared.validation;

import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Regras de hostname para {@code tenants.custom_domain} — fonte única do formato aceito.
 *
 * <p>Existe como classe utilitária, e não como um {@code @Constraint} do estilo {@link CPF}/{@link UF},
 * porque o mesmo formato precisa ser aplicado em dois lugares de naturezas diferentes: o
 * {@code @Pattern} do DTO (que exige uma <em>constante de compilação</em>) e a releitura defensiva do
 * valor já gravado no banco.
 *
 * <p><b>Por que validar o que já está no banco.</b> Desde que o {@code custom_domain} passou a
 * alimentar a allowlist de CORS, ele deixou de ser um dado inerte. A validação do DTO só cobre
 * escritas futuras pelo {@code adminUpdate} — não cobre as linhas gravadas antes de existir validação
 * nenhuma, nem um {@code UPDATE} manual no banco durante um incidente. Quem monta a allowlist trata o
 * banco como entrada não-confiável.
 *
 * <p><b>O caractere que mais importa aqui é a vírgula.</b>
 * {@code CorsConfiguration.setAllowedOrigins} quebra cada valor por vírgula internamente
 * ({@code parseCommaDelimitedOrigin}), então {@code "cliente.com,evil.com"} numa única linha do banco
 * viraria <em>duas</em> origins liberadas — mesmo com comparação exata. Rejeitar vírgula não é
 * capricho de formato, é o que fecha esse vetor.
 */
public final class HostnameRules {

    /**
     * Hostname com ao menos um ponto: rótulos alfanuméricos de 1-63 caracteres, hífen permitido no
     * miolo mas não nas pontas. Sem esquema, porta, caminho, curinga, vírgula ou espaço.
     *
     * <p>Precisa ser {@code public static final String} literal para poder ser concatenado no
     * {@code @Pattern} do DTO.
     */
    public static final String HOSTNAME_REGEX =
            "(?!-)[A-Za-z0-9-]{1,63}(?<!-)(?:\\.(?!-)[A-Za-z0-9-]{1,63}(?<!-))+";

    /** Limite real de um FQDN. A coluna é {@code VARCHAR(255)}, com folga. */
    public static final int MAX_LENGTH = 253;

    private static final Pattern COMPILED = Pattern.compile("^" + HOSTNAME_REGEX + "$");

    private HostnameRules() {}

    /**
     * Canoniza e valida um hostname.
     *
     * @return o host em minúsculas, sem espaços nas bordas e sem o ponto final de FQDN absoluto;
     *         ou {@code null} se o valor for nulo, vazio ou não for um hostname válido.
     */
    public static String normalize(String raw) {
        if (raw == null) return null;

        String host = raw.strip().toLowerCase(Locale.ROOT);
        // "cliente.com.br." é um FQDN absoluto válido no DNS, mas não numa origin HTTP.
        if (host.endsWith(".")) {
            host = host.substring(0, host.length() - 1);
        }
        if (host.isEmpty() || host.length() > MAX_LENGTH) return null;

        return COMPILED.matcher(host).matches() ? host : null;
    }
}
