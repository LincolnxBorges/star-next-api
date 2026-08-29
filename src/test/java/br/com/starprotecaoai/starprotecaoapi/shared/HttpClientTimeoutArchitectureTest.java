package br.com.starprotecaoai.starprotecaoapi.shared;

import br.com.starprotecaoai.starprotecaoapi.StarProtecaoApiApplication;
import com.tngtech.archunit.core.domain.JavaClasses;
import com.tngtech.archunit.core.importer.ClassFileImporter;
import org.junit.jupiter.api.Test;

import static com.tngtech.archunit.lang.syntax.ArchRuleDefinition.noClasses;
import static org.assertj.core.api.Assertions.assertThat;

/**
 * Invariante: <b>nenhuma classe de produção chama {@code RestClient.builder()}</b>, o método estático.
 *
 * <h3>Por que uma regra arquitetural, e não um teste por cliente</h3>
 * As propriedades {@code spring.http.clients.connect-timeout} / {@code read-timeout} configuram o
 * <b>bean</b> {@code RestClient.Builder}. O método estático monta a própria fábrica e as ignora — e a
 * fábrica default espera a resposta do servidor <b>para sempre</b>.
 *
 * <p>Foi exatamente assim que quatro clientes deste projeto ficaram sem timeout nenhum apesar de o
 * projeto ser Boot 4: {@code WhatsAppCloudApiClient} (chamado de dentro do {@code NotificationRetryJob},
 * na thread do scheduler), {@code PowerCrmClient} e {@code WdApiFipeClient} (chamados na thread de
 * request do funil público, com o associado olhando para o spinner) e o envio de e-mail, que estava no
 * SDK da Resend. A linha errada é indistinguível da certa a olho nu — {@code RestClient.builder()}
 * contra {@code restClientBuilder} — e o dano só aparece quando um provedor trava, em produção.
 *
 * <p>Um teste por cliente não protegeria o <b>quinto</b>. Esta regra protege.
 *
 * <p>⚠️ Se este teste quebrou, injete o bean {@code RestClient.Builder} no construtor em vez de
 * chamar o estático. Precisando de um orçamento diferente do piso global, sobrescreva com
 * {@code .requestFactory(...)} — como faz o {@code CepLookupService}, que é a exceção deliberada
 * (3s/5s, mais apertado que o piso) e por isso está na lista abaixo.
 *
 * <p>Importa pela URL do code source, e não pelo {@code java.class.path}, pela mesma razão descrita
 * no {@code AiArchitectureTest}.
 */
class HttpClientTimeoutArchitectureTest {

    private static final String ROOT = "br.com.starprotecaoai.starprotecaoapi";

    private static final JavaClasses PRODUCTION = new ClassFileImporter()
            .importUrl(StarProtecaoApiApplication.class.getProtectionDomain().getCodeSource().getLocation());

    /** Controle: sem isto, um importer vazio faria a regra passar sem ter olhado nada. */
    @Test
    void classesDeProducaoForamImportadas() {
        assertThat(PRODUCTION.stream().filter(c -> c.getPackageName().startsWith(ROOT)).count())
                .as("classes de produção importadas")
                .isGreaterThan(100);
    }

    @Test
    void nenhumClienteUsaORestClientBuilderEstatico() {
        noClasses().that()
                .resideInAPackage(ROOT + "..")
                // O CepLookupService define os próprios 3s/5s explicitamente e é anterior a esta regra;
                // ele não tem o problema que a regra existe para impedir.
                .and().doNotHaveFullyQualifiedName(ROOT + ".customer.infrastructure.CepLookupService")
                .should().callMethod(org.springframework.web.client.RestClient.class, "builder")
                .because("""
                        RestClient.builder() (estático) ignora spring.http.clients.* e monta uma \
                        fábrica que espera a resposta para sempre; uma chamada pendurada prende a \
                        thread do scheduler ou a do Tomcat. Injete o bean RestClient.Builder.""")
                .check(PRODUCTION);
    }
}
