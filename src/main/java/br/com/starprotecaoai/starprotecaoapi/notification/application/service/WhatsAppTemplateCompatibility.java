package br.com.starprotecaoai.starprotecaoapi.notification.application.service;

import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.MessageTemplate;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateButtonDefinition;
import br.com.starprotecaoai.starprotecaoapi.whatsapp.infrastructure.WhatsAppCloudApiClient.TemplateComponentDefinition;

import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Decide se um template aprovado na WABA <b>pode ser usado por esta plataforma</b>.
 *
 * <p>Não é a mesma pergunta que "a Meta aprovou". A Meta aprova qualquer template bem-formado; o que
 * esta classe verifica é se ele cabe no <b>único</b> formato de envio que o
 * {@code TenantWhatsAppSender} monta: um componente {@code body} com exatamente dois parâmetros
 * posicionais — {@code {{1}}} = nome do destinatário, {@code {{2}}} = a mensagem do gatilho.
 * Qualquer componente que a Meta exija além desse produz erro 132000 no envio real, e o operador só
 * descobriria pelo histórico, como {@code WHATSAPP/FALHOU}, dias depois.
 *
 * <p>Classe pura de propósito: sem Spring, sem I/O, tudo estático. É a regra mais densa da feature e
 * a que mais precisa de teste tabelado; morando no service, testar contagem de {@code {{n}}} exigiria
 * montar mock de repositório.
 *
 * <p>Mora em {@code notification} e não em {@code whatsapp} porque a convenção dos dois parâmetros é
 * do remetente de notificações, não da Graph API. O cliente HTTP fica burro: fala protocolo e devolve
 * metadado; a política fica onde está a convenção.
 */
public final class WhatsAppTemplateCompatibility {

    private WhatsAppTemplateCompatibility() {
    }

    /**
     * Captura o <b>token</b> dentro das chaves, e não apenas a ocorrência de {@code "{{"}: é o que
     * permite distinguir {@code {{1}}} (posicional) de {@code {{nome}}} (nomeado) sem depender do
     * campo {@code parameter_format}, que não existe na versão pinada da Graph API.
     */
    private static final Pattern PLACEHOLDER = Pattern.compile("\\{\\{\\s*([^}\\s]+)\\s*}}");

    private static final Set<Integer> INDICES_ESPERADOS = Set.of(1, 2);

    /** Botões que obrigam a mandar um componente próprio no envio — que este cliente não monta. */
    private static final Set<String> BOTOES_QUE_EXIGEM_PARAMETRO =
            Set.of("COPY_CODE", "FLOW", "MPM", "CATALOG");

    /**
     * @param motivo por que o template <b>não</b> serve; {@code null} quando serve.
     * @param aviso  ressalva que não impede o uso (hoje: categoria {@code MARKETING}).
     */
    public record Resultado(String motivo, String aviso) {

        public boolean compativel() {
            return motivo == null;
        }

        static Resultado incompativel(String motivo) {
            return new Resultado(motivo, null);
        }

        static Resultado compativel(String aviso) {
            return new Resultado(null, aviso);
        }
    }

    public static Resultado avaliar(MessageTemplate template) {
        if (template == null) {
            return Resultado.incompativel("Template não encontrado na WABA.");
        }

        // Contra "APPROVED", nunca contra "≠ REJECTED": PENDING, PAUSED, DISABLED, IN_APPEAL e
        // LIMIT_EXCEEDED também não entregam, e cada um pede uma ação diferente do operador.
        if (!"APPROVED".equalsIgnoreCase(template.status())) {
            return Resultado.incompativel(
                    "Template está com status " + template.status() + " na Meta; só APPROVED pode ser usado.");
        }

        // AUTHENTICATION exige componente de botão OTP e a recomendação de segurança — estruturalmente
        // incompatível com um envio de corpo simples, não é questão de gosto.
        if ("AUTHENTICATION".equalsIgnoreCase(template.category())) {
            return Resultado.incompativel(
                    "Template da categoria AUTHENTICATION exige botão de código e não serve para notificação.");
        }

        List<TemplateComponentDefinition> componentes =
                template.components() != null ? template.components() : List.of();

        String motivoCabecalho = avaliarCabecalho(componentes);
        if (motivoCabecalho != null) {
            return Resultado.incompativel(motivoCabecalho);
        }

        String motivoBotoes = avaliarBotoes(componentes);
        if (motivoBotoes != null) {
            return Resultado.incompativel(motivoBotoes);
        }

        return avaliarCorpo(componentes, avisoDeCategoria(template.category()));
    }

    /** Quantos parâmetros posicionais distintos o corpo pede. -1 quando não dá para saber. */
    public static int parametrosDoCorpo(MessageTemplate template) {
        if (template == null || template.components() == null) {
            return -1;
        }
        List<TemplateComponentDefinition> corpos = componentesDoTipo(template.components(), "BODY");
        if (corpos.size() != 1) {
            return -1;
        }
        Set<Integer> indices = indicesPosicionais(corpos.getFirst().text());
        return indices == null ? -1 : indices.size();
    }

    private static Resultado avaliarCorpo(List<TemplateComponentDefinition> componentes, String aviso) {
        List<TemplateComponentDefinition> corpos = componentesDoTipo(componentes, "BODY");
        if (corpos.isEmpty()) {
            return Resultado.incompativel("Template não tem componente BODY.");
        }
        if (corpos.size() > 1) {
            return Resultado.incompativel("Template tem mais de um componente BODY.");
        }

        TemplateComponentDefinition corpo = corpos.getFirst();
        Set<Integer> indices = indicesPosicionais(corpo.text());
        if (indices == null) {
            return Resultado.incompativel(
                    "O corpo usa parâmetro nomeado ({{nome}}); esta plataforma envia parâmetros posicionais.");
        }
        if (!INDICES_ESPERADOS.equals(indices)) {
            return Resultado.incompativel(String.format(
                    "O corpo precisa usar exatamente {{1}} e {{2}} (encontrado: %s). A plataforma envia "
                            + "{{1}} = nome do destinatário e {{2}} = a mensagem do aviso.",
                    indices.isEmpty() ? "nenhum parâmetro" : formatar(indices)));
        }

        // Conferência, não fonte: divergir do exemplo guardado pela Meta significa que estamos lendo o
        // texto errado. Melhor recusar do que gravar um mapeamento que falha no envio real.
        if (corpo.example() != null && corpo.example().bodyText() != null
                && !corpo.example().bodyText().isEmpty()) {
            List<String> exemplo = corpo.example().bodyText().getFirst();
            if (exemplo != null && exemplo.size() != INDICES_ESPERADOS.size()) {
                return Resultado.incompativel(
                        "O exemplo do corpo na Meta tem " + exemplo.size() + " valor(es), mas o texto pede 2; "
                                + "revise o template antes de mapeá-lo.");
            }
        }

        return Resultado.compativel(aviso);
    }

    private static String avaliarCabecalho(List<TemplateComponentDefinition> componentes) {
        for (TemplateComponentDefinition header : componentesDoTipo(componentes, "HEADER")) {
            String formato = header.format();
            // Cabeçalho de mídia exige um componente `header` no envio MESMO SEM variável nenhuma —
            // por isso a checagem é pelo formato, e contar placeholder aqui não pegaria o caso.
            if (formato != null && !"TEXT".equalsIgnoreCase(formato)) {
                return "Template tem cabeçalho de " + formato
                        + "; esta plataforma envia apenas o corpo da mensagem.";
            }
            if (temPlaceholder(header.text())) {
                return "O cabeçalho do template tem variável; esta plataforma envia apenas o corpo.";
            }
        }
        return null;
    }

    private static String avaliarBotoes(List<TemplateComponentDefinition> componentes) {
        for (TemplateComponentDefinition bloco : componentesDoTipo(componentes, "BUTTONS")) {
            if (bloco.buttons() == null) {
                continue;
            }
            for (TemplateButtonDefinition botao : bloco.buttons()) {
                String tipo = botao.type() != null ? botao.type().toUpperCase() : "";
                // QUICK_REPLY, PHONE_NUMBER e URL estática não pedem parâmetro no envio: recusá-los
                // reprovaria templates perfeitamente utilizáveis.
                if (BOTOES_QUE_EXIGEM_PARAMETRO.contains(tipo)) {
                    return "Template tem botão " + tipo + ", que exige um parâmetro que esta plataforma não envia.";
                }
                if ("URL".equals(tipo) && temPlaceholder(botao.url())) {
                    return "Template tem botão de URL com variável, que esta plataforma não preenche.";
                }
            }
        }
        return null;
    }

    private static List<TemplateComponentDefinition> componentesDoTipo(
            List<TemplateComponentDefinition> componentes, String tipo) {
        // Case-insensitive porque a DEFINIÇÃO vem maiúscula ("BODY") e o ENVIO usa minúscula ("body").
        return componentes.stream()
                .filter(c -> c != null && c.type() != null && tipo.equalsIgnoreCase(c.type()))
                .toList();
    }

    /**
     * Índices posicionais <b>distintos</b> do texto — {@code null} se algum token não for inteiro.
     *
     * <p>Distintos, e não ocorrências: a Meta permite repetir a mesma variável, e
     * {@code "{{1}}, {{1}} e {{2}}"} pede dois parâmetros, não três. Um {@code split("{{")} erraria.
     */
    private static Set<Integer> indicesPosicionais(String texto) {
        Set<Integer> indices = new TreeSet<>();
        if (texto == null) {
            return indices;
        }
        Matcher m = PLACEHOLDER.matcher(texto);
        while (m.find()) {
            String token = m.group(1);
            try {
                indices.add(Integer.valueOf(token));
            } catch (NumberFormatException e) {
                return null;
            }
        }
        return indices;
    }

    private static boolean temPlaceholder(String texto) {
        return texto != null && PLACEHOLDER.matcher(texto).find();
    }

    private static String formatar(Set<Integer> indices) {
        return indices.stream().map(i -> "{{" + i + "}}").reduce((a, b) -> a + ", " + b).orElse("");
    }

    /**
     * {@code MARKETING} entrega, mas está sujeita ao limite de mensagens por usuário e pode ser
     * descartada pela Meta — por isso avisa em vez de recusar. Os oito gatilhos desta plataforma são
     * transacionais, então o correto é {@code UTILITY}; quem cadastra, porém, é o tenant, e recusar
     * travaria uma operadora que já tem o template aprovado e funcionando.
     */
    private static String avisoDeCategoria(String categoria) {
        if ("MARKETING".equalsIgnoreCase(categoria)) {
            return "Template está na categoria MARKETING: a Meta aplica limite por usuário e pode "
                    + "descartar o envio. Para avisos de status, prefira um template UTILITY.";
        }
        return null;
    }
}
