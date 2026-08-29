package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.MessageTemplate;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateButtonDefinition;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateComponentDefinition;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateExample;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A regra que separa "a Meta aprovou" de "esta plataforma consegue enviar".
 *
 * <p>Tabelado e sem mock de propósito: é a regra mais densa do cadastro de templates HSM, e cada caso
 * aqui corresponde a um envio que a Meta rejeitaria com erro 132000 — falha que, sem esta validação,
 * só apareceria no histórico como {@code WHATSAPP/FALHOU}, dias depois do cadastro.
 */
class WhatsAppTemplateCompatibilityTest {

    private static TemplateComponentDefinition corpo(String texto) {
        return new TemplateComponentDefinition("BODY", null, texto, null, null);
    }

    private static TemplateComponentDefinition corpo(String texto, List<String> exemplo) {
        return new TemplateComponentDefinition("BODY", null, texto, null,
                new TemplateExample(List.of(exemplo)));
    }

    private static MessageTemplate template(TemplateComponentDefinition... componentes) {
        return new MessageTemplate("1", "aviso", "pt_BR", "APPROVED", "UTILITY", List.of(componentes));
    }

    private static WhatsAppTemplateCompatibility.Resultado avaliar(TemplateComponentDefinition... comps) {
        return WhatsAppTemplateCompatibility.avaliar(template(comps));
    }

    // --- corpo: contagem de parâmetros ---

    @Test
    void aprovaCorpoComExatamenteDoisPlaceholdersPosicionais() {
        var r = avaliar(corpo("Olá {{1}}, {{2}}"));
        assertThat(r.compativel()).isTrue();
        assertThat(r.motivo()).isNull();
        assertThat(r.aviso()).isNull();
    }

    /** A Meta permite repetir a variável: {@code {{1}}} duas vezes continua sendo UM parâmetro. */
    @Test
    void contaIndicesDistintosENaoOcorrencias() {
        assertThat(avaliar(corpo("{{1}}, tudo bem {{1}}? {{2}}")).compativel()).isTrue();
    }

    @Test
    void toleraEspacoDentroDasChaves() {
        assertThat(avaliar(corpo("Olá {{ 1 }}, {{ 2 }}")).compativel()).isTrue();
    }

    @ParameterizedTest
    @ValueSource(strings = {
            "Olá {{1}}",                    // um só
            "Olá {{1}}, {{2}}, {{3}}",      // três
            "Aviso da operadora",           // nenhum
            "Olá {{1}}, veja {{3}}"         // com buraco no meio
    })
    void recusaCorpoQueNaoUsaExatamenteUmEDois(String texto) {
        var r = avaliar(corpo(texto));
        assertThat(r.compativel()).isFalse();
        assertThat(r.motivo()).contains("{{1}} e {{2}}");
    }

    @Test
    void recusaPlaceholderNomeado() {
        var r = avaliar(corpo("Olá {{customer_name}}, {{mensagem}}"));
        assertThat(r.compativel()).isFalse();
        assertThat(r.motivo()).contains("parâmetro nomeado");
    }

    // --- corpo: presença e conferência com o exemplo ---

    @Test
    void recusaTemplateSemComponenteBody() {
        var r = avaliar(new TemplateComponentDefinition("FOOTER", null, "Operadora X", null, null));
        assertThat(r.motivo()).isEqualTo("Template não tem componente BODY.");
    }

    @Test
    void recusaTemplateComMaisDeUmBody() {
        var r = avaliar(corpo("Olá {{1}}, {{2}}"), corpo("outro {{1}} {{2}}"));
        assertThat(r.motivo()).isEqualTo("Template tem mais de um componente BODY.");
    }

    @Test
    void comparaOTipoDoComponenteIgnorandoCaixa() {
        var minusculo = new TemplateComponentDefinition("body", null, "Olá {{1}}, {{2}}", null, null);
        assertThat(avaliar(minusculo).compativel()).isTrue();
    }

    /** Template sem exemplo guardado (ou com {@code example} vazio) não pode ser recusado por isso. */
    @Test
    void aceitaQuandoOExemploEstaAusente() {
        var semExample = new TemplateComponentDefinition("BODY", null, "Olá {{1}}, {{2}}", null, null);
        var exampleVazio = new TemplateComponentDefinition("BODY", null, "Olá {{1}}, {{2}}", null,
                new TemplateExample(null));
        assertThat(avaliar(semExample).compativel()).isTrue();
        assertThat(avaliar(exampleVazio).compativel()).isTrue();
    }

    @Test
    void recusaQuandoOExemploDivergeDaContagemDoTexto() {
        var r = avaliar(corpo("Olá {{1}}, {{2}}", List.of("Maria")));
        assertThat(r.compativel()).isFalse();
        assertThat(r.motivo()).contains("exemplo do corpo na Meta tem 1 valor");
    }

    // --- cabeçalho ---

    @Test
    void aceitaCabecalhoDeTextoSemVariavel() {
        var header = new TemplateComponentDefinition("HEADER", "TEXT", "Aviso da operadora", null, null);
        assertThat(avaliar(header, corpo("Olá {{1}}, {{2}}")).compativel()).isTrue();
    }

    @Test
    void recusaCabecalhoDeTextoComVariavel() {
        var header = new TemplateComponentDefinition("HEADER", "TEXT", "Olá {{1}}", null, null);
        assertThat(avaliar(header, corpo("Olá {{1}}, {{2}}")).motivo()).contains("cabeçalho do template tem variável");
    }

    /** Cabeçalho de mídia exige o componente `header` no envio mesmo sem variável nenhuma. */
    @Test
    void recusaCabecalhoDeMidiaAindaQueSemVariavel() {
        var header = new TemplateComponentDefinition("HEADER", "IMAGE", null, null, null);
        assertThat(avaliar(header, corpo("Olá {{1}}, {{2}}")).motivo()).contains("cabeçalho de IMAGE");
    }

    // --- botões ---

    @Test
    void aceitaQuickReplyEUrlEstatica() {
        var botoes = new TemplateComponentDefinition("BUTTONS", null, null, List.of(
                new TemplateButtonDefinition("QUICK_REPLY", "Ok", null),
                new TemplateButtonDefinition("URL", "Abrir", "https://starnext.com.br/area")), null);
        assertThat(avaliar(botoes, corpo("Olá {{1}}, {{2}}")).compativel()).isTrue();
    }

    @Test
    void recusaBotaoDeUrlComVariavelNoSufixo() {
        var botoes = new TemplateComponentDefinition("BUTTONS", null, null, List.of(
                new TemplateButtonDefinition("URL", "Abrir", "https://x.com/{{1}}")), null);
        assertThat(avaliar(botoes, corpo("Olá {{1}}, {{2}}")).motivo()).contains("botão de URL com variável");
    }

    @ParameterizedTest
    @ValueSource(strings = {"COPY_CODE", "FLOW", "MPM", "CATALOG"})
    void recusaBotoesQueExigemParametro(String tipo) {
        var botoes = new TemplateComponentDefinition("BUTTONS", null, null, List.of(
                new TemplateButtonDefinition(tipo, "Ação", null)), null);
        assertThat(avaliar(botoes, corpo("Olá {{1}}, {{2}}")).motivo()).contains("botão " + tipo);
    }

    @Test
    void ignoraORodape() {
        var footer = new TemplateComponentDefinition("FOOTER", null, "Operadora X", null, null);
        assertThat(avaliar(footer, corpo("Olá {{1}}, {{2}}")).compativel()).isTrue();
    }

    // --- status e categoria ---

    @ParameterizedTest
    @ValueSource(strings = {"PENDING", "REJECTED", "PAUSED", "DISABLED", "IN_APPEAL", "LIMIT_EXCEEDED"})
    void recusaQualquerStatusQueNaoSejaApproved(String status) {
        var t = new MessageTemplate("1", "aviso", "pt_BR", status, "UTILITY",
                List.of(corpo("Olá {{1}}, {{2}}")));
        var r = WhatsAppTemplateCompatibility.avaliar(t);
        assertThat(r.compativel()).isFalse();
        assertThat(r.motivo()).contains(status).contains("só APPROVED");
    }

    @Test
    void recusaCategoriaAuthentication() {
        var t = new MessageTemplate("1", "otp", "pt_BR", "APPROVED", "AUTHENTICATION",
                List.of(corpo("Olá {{1}}, {{2}}")));
        assertThat(WhatsAppTemplateCompatibility.avaliar(t).motivo()).contains("AUTHENTICATION");
    }

    /** MARKETING entrega, mas com limite por usuário — avisa, não recusa. */
    @Test
    void aceitaCategoriaMarketingComAviso() {
        var t = new MessageTemplate("1", "promo", "pt_BR", "APPROVED", "MARKETING",
                List.of(corpo("Olá {{1}}, {{2}}")));
        var r = WhatsAppTemplateCompatibility.avaliar(t);
        assertThat(r.compativel()).isTrue();
        assertThat(r.aviso()).contains("MARKETING");
    }

    @Test
    void templateNuloEIncompativel() {
        assertThat(WhatsAppTemplateCompatibility.avaliar(null).motivo()).contains("não encontrado");
    }

    // --- contagem exposta para a listagem de disponíveis ---

    @Test
    void parametrosDoCorpoContaIndicesDistintosEdevolveMenosUmQuandoNaoDaParaSaber() {
        assertThat(WhatsAppTemplateCompatibility.parametrosDoCorpo(template(corpo("{{1}} {{1}} {{2}}")))).isEqualTo(2);
        assertThat(WhatsAppTemplateCompatibility.parametrosDoCorpo(template(corpo("sem variável")))).isZero();
        assertThat(WhatsAppTemplateCompatibility.parametrosDoCorpo(template(corpo("{{nome}}")))).isEqualTo(-1);
        assertThat(WhatsAppTemplateCompatibility.parametrosDoCorpo(null)).isEqualTo(-1);
    }
}
