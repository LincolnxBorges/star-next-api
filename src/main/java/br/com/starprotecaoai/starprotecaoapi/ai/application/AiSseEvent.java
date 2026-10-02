package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Um evento do stream SSE do assistente. O runtime devolve {@code Flux<AiSseEvent>}; o controller só
 * traduz {@link #name()}/{@link #data()} para o frame SSE (nunca re-serializa — o {@code data()} já é JSON pronto).
 *
 * <p>Cinco tipos:
 * <ul>
 *   <li>{@code token} — chunk de narração em markdown, como string JSON (o front faz {@code JSON.parse} e concatena);</li>
 *   <li>{@code tool} — resultado estruturado de UMA invocação de tool bem-sucedida:
 *       {@code {tool, nature, payload}}, onde {@code payload} é o JSON do result da tool <b>verbatim</b>;</li>
 *   <li>{@code notice} — aviso para o front mostrar fora da narração (banner): {@code {code}}. NÃO é terminal —
 *       o modelo continua narrando e o turno termina com {@code done}. Sai no máximo uma vez por código por turno;</li>
 *   <li>{@code done} — fim do turno: {@code {conversationId}};</li>
 *   <li>{@code error} — o turno abortou depois de o stream já ter começado: {@code {code}}. É terminal e
 *       substitui o {@code done} (um turno termina com exatamente um dos dois).</li>
 * </ul>
 *
 * <p><b>Segurança:</b> o {@code payloadJson} é o resultado JÁ ESCOPADO da tool (rodou sob o
 * {@code DataScope} do solicitante) — exatamente o dado que o modelo ia narrar, só que estruturado.
 * Nenhum dado novo é exposto; isto é transporte, não autorização.
 */
public sealed interface AiSseEvent permits AiSseEvent.Token, AiSseEvent.Tool, AiSseEvent.Notice,
        AiSseEvent.Done, AiSseEvent.Error {

    /** Nome do evento SSE (campo {@code event:}): {@code "token"}, {@code "tool"}, {@code "notice"}, {@code "done"} ou {@code "error"}. */
    String name();

    /** Corpo do evento já serializado (JSON válido) — vai cru no campo {@code data:}. */
    String data();

    /** Chunk de narração do modelo. */
    record Token(String text) implements AiSseEvent {
        @Override
        public String name() {
            return "token";
        }

        @Override
        public String data() {
            // JSON-encoda o token: um token com '\n' (markdown/listas) sem encode quebraria o framing SSE
            // (linhas sem prefixo 'data:'). O front faz JSON.parse de cada data.
            return Json.string(text);
        }
    }

    /** Resultado estruturado de uma tool que teve SUCCESS no gateway. */
    record Tool(String tool, ToolNature nature, String payloadJson) implements AiSseEvent {
        @Override
        public String name() {
            return "tool";
        }

        @Override
        public String data() {
            // payloadJson embutido VERBATIM: já é JSON válido (saiu do aiStrictObjectMapper no gateway).
            // Re-serializar viraria double-encode (uma string JSON dentro do envelope) e quebraria o front.
            String payload = (payloadJson == null || payloadJson.isBlank()) ? "null" : payloadJson;
            return "{\"tool\":" + Json.string(tool)
                    + ",\"nature\":" + Json.string(nature == null ? null : nature.name())
                    + ",\"payload\":" + payload + "}";
        }
    }

    /**
     * Aviso fora da narração (banner). Como no {@link Error}, só o código vai ao cliente; o front escolhe o texto.
     * O modelo recebe a mesma recusa em texto e a narra — o banner complementa, não substitui.
     */
    record Notice(NoticeCode code) implements AiSseEvent {
        @Override
        public String name() {
            return "notice";
        }

        @Override
        public String data() {
            return "{\"code\":" + Json.string(code.name()) + "}";
        }
    }

    /** Fim do turno; ecoa o id da conversa (pode ser {@code null} no modo single-turn). */
    record Done(String conversationId) implements AiSseEvent {
        @Override
        public String name() {
            return "done";
        }

        @Override
        public String data() {
            return "{\"conversationId\":" + Json.string(conversationId) + "}";
        }
    }

    /**
     * Turno abortado no meio do stream. Só o código vai ao cliente — nunca a mensagem da exceção (detalhe
     * interno); o front escolhe o texto pelo código.
     */
    record Error(ErrorCode code) implements AiSseEvent {
        @Override
        public String name() {
            return "error";
        }

        @Override
        public String data() {
            return "{\"code\":" + Json.string(code.name()) + "}";
        }
    }

    /** Por que o turno abortou — o front distingue "reformule a pergunta" de "tente de novo". */
    enum ErrorCode {
        /** O teto de rodadas de tool do turno estourou (freio duro contra loop). Reformular resolve. */
        ROUND_LIMIT,
        /** O turno passou do tempo máximo do SSE. Uma pergunta mais estreita costuma resolver. */
        TIMEOUT,
        /** Qualquer outra falha (provedor fora, bug). Tentar de novo pode resolver. */
        INTERNAL
    }

    /** Por que o front deve mostrar um banner. Código novo aqui não exige tipo de evento novo. */
    enum NoticeCode {
        /** A quota de uso do assistente do tenant estourou na janela; as tools estão recusadas até ela andar. */
        QUOTA_EXCEEDED
    }

    /** Serialização mínima de String → literal JSON (só isso; sem módulos). */
    final class Json {
        private static final ObjectMapper MAPPER = new ObjectMapper();

        private Json() {
        }

        static String string(String value) {
            if (value == null) {
                return "null";
            }
            try {
                return MAPPER.writeValueAsString(value);
            } catch (JsonProcessingException e) {
                return "\"\""; // literal seguro; nunca deixa a serialização derrubar o stream
            }
        }
    }
}
