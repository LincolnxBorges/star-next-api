package br.com.starprotecaoai.starprotecaoapi.shared;

import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariante: <b>nenhuma propriedade sensível de {@code src/main/resources} tem valor padrão
 * versionado</b> — {@code ${VAR:}} vazio ou {@code ${VAR}} sem default, nunca {@code ${VAR:valor}}.
 *
 * <p>Existe porque aconteceu: o {@code application-dev.properties} trazia uma chave real da Resend como
 * default de {@code RESEND_API_KEY}. Quem rodasse o profile {@code dev} sem a variável — inclusive o job
 * E2E do CI — mandava e-mail com a conta de outra pessoa, e a chave ficou no histórico do git.
 *
 * <p>"Sensível" é decidido pelo <b>nome da propriedade</b> (key, secret, token, password...), não pelo
 * formato do valor: um teste por formato de chave não protegeria o próximo provedor.
 *
 * <p>⚠️ Se este teste quebrou, tire o default e documente a variável no {@code .env.example}. Os
 * resources de <b>teste</b> ficam de fora de propósito: lá os valores são falsos e fixos.
 */
class NoSecretDefaultsTest {

    private static final Path RESOURCES = Path.of("src/main/resources");

    /** Nome da propriedade que indica conteúdo sensível. */
    private static final Pattern SENSITIVE_NAME = Pattern.compile(
            "(?i)(api[-_.]?key|secret|token|password|passwd|private[-_.]?key|credential|access[-_.]?key|dsn)");

    /** {@code chave=${VAR:default}} com default não vazio. */
    private static final Pattern PLACEHOLDER_WITH_DEFAULT = Pattern.compile(
            "^\\s*([^#=\\s][^=]*?)\\s*=\\s*\\$\\{[A-Z0-9_]+:([^}]+)}");

    /** {@code chave=valor} literal, sem placeholder. */
    private static final Pattern LITERAL_VALUE = Pattern.compile(
            "^\\s*([^#=\\s][^=]*?)\\s*=\\s*([^$\\s].*)$");

    /** Nomes que casam o padrão mas não carregam segredo (duração/contagem de token, tamanho de cache). */
    private static final Pattern NOT_A_SECRET = Pattern.compile(
            "(?i)(expiration|max-keys|token-uri|-url$|\\.url$)");

    @Test
    void propriedadesSensiveisNaoTemValorPadraoVersionado() throws IOException {
        List<String> violations = new ArrayList<>();

        try (Stream<Path> files = Files.list(RESOURCES)) {
            for (Path file : files.filter(p -> p.toString().endsWith(".properties")).toList()) {
                List<String> lines = Files.readAllLines(file);
                for (int i = 0; i < lines.size(); i++) {
                    String line = lines.get(i);
                    for (Pattern pattern : List.of(PLACEHOLDER_WITH_DEFAULT, LITERAL_VALUE)) {
                        Matcher m = pattern.matcher(line);
                        if (m.find() && SENSITIVE_NAME.matcher(m.group(1)).find()
                                && !NOT_A_SECRET.matcher(m.group(1)).find()) {
                            // Só o nome e a posição: a mensagem do teste não pode reexpor o segredo.
                            violations.add(file.getFileName() + ":" + (i + 1) + " " + m.group(1));
                        }
                    }
                }
            }
        }

        assertThat(violations)
                .as("propriedade sensível com valor versionado — use ${VAR:} e documente no .env.example")
                .isEmpty();
    }
}
