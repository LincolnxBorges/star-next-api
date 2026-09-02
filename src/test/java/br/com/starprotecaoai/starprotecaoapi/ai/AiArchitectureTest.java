package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiTool;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolSpec;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import com.tngtech.archunit.core.domain.JavaClass;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariantes arquiteturais do módulo de IA, verificados por varredura do bytecode — valem para a tool
 * nº 12 sem que ninguém precise lembrar deles.
 *
 * <ol>
 *   <li>Nenhuma classe de {@code ai..} depende de {@code TenantContextHolder} nem de
 *       {@code SecurityContextHolder} (ThreadLocal). O escopo é capturado na thread do request pelo
 *       {@code AiScopeFactory} (via {@code @AuthenticationPrincipal} + o {@code TenantAccessValidator}
 *       shared) e passado EXPLÍCITO às tools — ler ThreadLocal dentro de uma tool retorna null em
 *       streaming SSE e vaza cross-tenant quando "consertado" com herança de thread.</li>
 *   <li>Toda tool que admite {@code SELLER} lê o vendedor do escopo (ver
 *       {@link #toolQuePermiteSellerEscopaPeloVendedor()}).</li>
 * </ol>
 *
 * <p>Importa pela URL do code source (diretório de saída {@code main}) porque o {@code java.class.path}
 * não é enumerável pelo importer padrão do ArchUnit dentro do test worker do Gradle.
 */
class AiArchitectureTest {

    private static final String AI_PACKAGE = "br.com.starprotecaoai.starprotecaoapi.ai";

    private static final String TOOL_PACKAGE = AI_PACKAGE + ".application.tool";

    private static final String SELLER = "SELLER";

    /** Ler qualquer um dos dois é evidência de que a tool considerou o vendedor ao montar a query. */
    private static final Set<String> ACESSORES_DE_VENDEDOR = Set.of("sellerId", "isSellerScoped");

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

    /**
     * Se o spec de uma tool admite {@code SELLER}, a tool PRECISA ler o vendedor do
     * {@link DataScope} para escopar suas queries.
     *
     * <p>Três tools ({@code registrar_pagamento}, {@code avancar_status_sinistro},
     * {@code indice_de_sinistralidade}) carregam por {@code unitId} e não filtram por vendedor. Isso só é
     * seguro porque {@code allowedRoles} exclui SELLER — o que faz de um campo de <b>autorização</b> a
     * fronteira de <b>isolamento de dados</b>. Sem esta guarda, acrescentar {@code "SELLER"} àquele
     * {@code Set.of(...)} parece uma mudança de permissão de uma palavra e dá ao vendedor qualquer
     * lançamento ou sinistro da unidade inteira. O teste amarra as duas coisas: quem admite o papel
     * assume o filtro junto.
     *
     * <p>Ler o vendedor não é a única forma correta: uma tool que <b>entrega o {@link DataScope} inteiro</b>
     * a um service (como {@code resumo_do_funil} e {@code saude_financeira} fazem) também não perdeu a
     * dimensão do vendedor — quem escopa é o callee, que recebeu o recorte completo. As duas formas passam;
     * o que a guarda proíbe é a tool que admite SELLER e simplesmente <i>ignora</i> o vendedor.
     *
     * <p><b>É um tripwire, não prova de isolamento.</b> Exige que a dimensão do vendedor não seja
     * descartada; não prova que o filtro esteja correto. A prova de vazamento-zero é do
     * {@code AiToolIsolationTest}, que exercita a tool de ponta a ponta pelo gateway com dois tenants.
     */
    @Test
    void toolQuePermiteSellerEscopaPeloVendedor() throws Exception {
        List<String> semEscopoDeVendedor = new ArrayList<>();
        List<String> semSpecLegivel = new ArrayList<>();
        int admitemSeller = 0;

        for (JavaClass javaClass : IMPORTED) {
            if (!javaClass.getPackageName().startsWith(TOOL_PACKAGE)) {
                continue;
            }
            Class<?> clazz = Class.forName(javaClass.getName());
            if (clazz.isInterface() || !AiTool.class.isAssignableFrom(clazz)) {
                continue;
            }
            AiToolSpec spec = readSpec(clazz);
            if (spec == null) {
                // Sem spec legível esta guarda ignoraria a tool em silêncio — que é o modo de falha que
                // ela existe para impedir. Falha alto em vez de dar um verde vazio.
                semSpecLegivel.add(clazz.getSimpleName());
                continue;
            }
            if (!spec.allowsRole(SELLER)) {
                continue;
            }
            admitemSeller++;
            if (!leSellerDoEscopo(javaClass) && !repassaEscopoInteiro(javaClass)) {
                semEscopoDeVendedor.add(spec.name());
            }
        }

        assertThat(semSpecLegivel)
                .as("tools sem AiToolSpec em campo estático (a guarda não consegue inspecioná-las)")
                .isEmpty();
        assertThat(admitemSeller)
                .as("controle: nº de tools que admitem SELLER — se zerar, a guarda passou vazia")
                .isPositive();
        assertThat(semEscopoDeVendedor)
                .as("tools que admitem SELLER mas descartam o vendedor — leia sellerId()/isSellerScoped(), "
                        + "ou entregue o DataScope inteiro a um service, ou tire SELLER do allowedRoles")
                .isEmpty();
    }

    /** Lê o spec do campo estático, sem instanciar a tool (todas têm dependências de construtor). */
    private static AiToolSpec readSpec(Class<?> clazz) throws IllegalAccessException {
        for (Field field : clazz.getDeclaredFields()) {
            if (Modifier.isStatic(field.getModifiers()) && field.getType() == AiToolSpec.class) {
                field.setAccessible(true);
                return (AiToolSpec) field.get(null);
            }
        }
        return null;
    }

    /** true se a tool chama {@code sellerId()} ou {@code isSellerScoped()} no escopo que recebeu. */
    private static boolean leSellerDoEscopo(JavaClass javaClass) {
        return javaClass.getMethodCallsFromSelf().stream()
                .anyMatch(call -> DataScope.class.getName().equals(call.getTargetOwner().getName())
                        && ACESSORES_DE_VENDEDOR.contains(call.getTarget().getName()));
    }

    /** true se a tool passa o {@link DataScope} adiante — o callee escopa com o recorte completo. */
    private static boolean repassaEscopoInteiro(JavaClass javaClass) {
        return javaClass.getMethodCallsFromSelf().stream()
                .filter(call -> !DataScope.class.getName().equals(call.getTargetOwner().getName()))
                .anyMatch(call -> call.getTarget().getRawParameterTypes().stream()
                        .anyMatch(t -> DataScope.class.getName().equals(t.getName())));
    }
}
