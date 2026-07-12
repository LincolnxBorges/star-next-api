package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariante arquitetural do módulo de IA: nenhuma classe de {@code ai..} pode depender de
 * {@code TenantContextHolder} nem de {@code SecurityContextHolder} (ThreadLocal). O escopo é capturado
 * na thread do request pelo {@code AiScopeFactory} (via {@code @AuthenticationPrincipal} + o
 * {@code TenantAccessValidator} shared) e passado EXPLÍCITO às tools — ler ThreadLocal dentro de uma
 * tool retorna null em streaming SSE e vaza cross-tenant quando "consertado" com herança de thread.
 *
 * <p>Importa pela URL do code source (diretório de saída {@code main}) porque o {@code java.class.path}
 * não é enumerável pelo importer padrão do ArchUnit dentro do test worker do Gradle.
 */
class AiArchitectureTest {

    private static final String AI_PACKAGE = "br.com.starprotecaoai.starprotecaoapi.ai";

    private static final JavaClasses IMPORTED = new ClassFileImporter()
            .importUrl(ToolGateway.class.getProtectionDomain().getCodeSource().getLocation());

    /** Controle: garante que o módulo foi realmente escaneado (senão as regras passariam vazias). */
    @Test
    void moduloDeIaFoiImportado() {
        long aiCount = IMPORTED.stream()
                .filter(c -> c.getPackageName().startsWith(AI_PACKAGE))
                .count();
        assertThat(aiCount).as("classes do módulo ai importadas").isGreaterThan(5);
    }

    @Test
    void aiNaoDependeDeTenantContextHolder() {
        noClasses().that().resideInAPackage(AI_PACKAGE + "..")
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("br.com.starprotecaoai.starprotecaoapi.shared.security.TenantContextHolder")
                .because("o escopo de IA viaja explícito no AiRequestScope; ThreadLocal quebra em streaming SSE")
                .check(IMPORTED);
    }

    @Test
    void aiNaoDependeDeSecurityContextHolder() {
        noClasses().that().resideInAPackage(AI_PACKAGE + "..")
                .should().dependOnClassesThat()
                .haveFullyQualifiedName("org.springframework.security.core.context.SecurityContextHolder")
                .because("identidade/papel vêm do AiRequestScope congelado, não do SecurityContext da thread")
                .check(IMPORTED);
    }
}
