package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;

/**
 * Um evento do stream SSE do assistente. O runtime devolve {@code Flux<AiSseEvent>}; o controller só
 * traduz {@link #name()}/{@link #data()} para o frame SSE (nunca re-serializa — o {@code data()} já é JSON pronto).
 *
 * <p>Três tipos na v1:
 * <ul>
 *   <li>{@code token} — chunk de narração em markdown, como string JSON (o front faz {@code JSON.parse} e concatena);</li>
 *   <li>{@code tool} — resultado estruturado de UMA invocação de tool bem-sucedida:
 *       {@code {tool, nature, payload}}, onde {@code payload} é o JSON do result da tool <b>verbatim</b>;</li>
 *   <li>{@code done} — fim do turno: {@code {conversationId}}.</li>
 * </ul>
 *
 * <p><b>Segurança:</b> o {@code payloadJson} é o resultado JÁ ESCOPADO da tool (rodou sob o
 * {@code EffectiveScope} do solicitante) — exatamente o dado que o modelo ia narrar, só que estruturado.
 * Nenhum dado novo é exposto; isto é transporte, não autorização.
 */
public sealed interface AiSseEvent permits AiSseEvent.Token, AiSseEvent.Tool, AiSseEvent.Done {

    /** Nome do evento SSE (campo {@code event:}): {@code "token"}, {@code "tool"} ou {@code "done"}. */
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
