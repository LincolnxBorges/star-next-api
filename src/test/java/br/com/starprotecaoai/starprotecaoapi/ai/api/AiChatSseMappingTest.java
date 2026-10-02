package br.com.starprotecaoai.starprotecaoapi.ai.api;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRoundLimitException;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.web.servlet.mvc.method.annotation.SseEmitter;

import java.io.IOException;
import java.util.Set;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Collectors;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;

/**
 * Tradução {@link AiSseEvent} → frame SSE nomeado (F0). É o contrato de wire que o front parseia à mão
 * (o {@code EventSource} nativo não serve: o endpoint é POST). O que importa aqui: o campo {@code event:}
 * certo, o {@code data:} em UMA linha e o payload da tool embutido <b>verbatim</b> (double-encode quebraria
 * o registry de renderers do front).
 */
class AiChatSseMappingTest {

    private final SseEmitter emitter = mock(SseEmitter.class);
    private final AtomicBoolean finished = new AtomicBoolean(false);

    /** Achata o evento montado (partes "event:", nome, "data:", payload…) num frame de texto só. */
    private String captureFrame() throws IOException {
        ArgumentCaptor<SseEmitter.SseEventBuilder> captor =
                ArgumentCaptor.forClass(SseEmitter.SseEventBuilder.class);
        verify(emitter).send(captor.capture());
        return captor.getValue().build().stream()
                .map(part -> String.valueOf(part.getData()))
                .collect(Collectors.joining());
    }

    @Test
    void tokenViraEventoTokenComStringJsonDeUmaLinha() throws IOException {
        // Um token multi-linha (markdown/listas do LLM) sem encode geraria linhas sem prefixo 'data:'.
        AiChatController.sendEvent(emitter, new AiSseEvent.Token("linha1\nlinha2"), finished);

        String frame = captureFrame();
        assertThat(frame).contains("event:token");
        assertThat(frame).contains("\"linha1\\nlinha2\""); // newline escapado dentro da string JSON
    }

    @Test
    void toolViraEventoToolComPayloadVerbatim() throws IOException {
        AiChatController.sendEvent(emitter,
                new AiSseEvent.Tool("resumo_do_funil", ToolNature.READ, "{\"total\":12,\"byStatus\":{\"PENDING\":5}}"),
                finished);

        String frame = captureFrame();
        assertThat(frame).contains("event:tool");
        assertThat(frame).contains("\"tool\":\"resumo_do_funil\"");
        assertThat(frame).contains("\"nature\":\"READ\"");
        // Embutido cru: se fosse re-serializado viraria "payload":"{\"total\":12...}" (string, não objeto).
        assertThat(frame).contains("\"payload\":{\"total\":12,\"byStatus\":{\"PENDING\":5}}");
        assertThat(frame).doesNotContain("\"payload\":\"{");
    }

    @Test
    void noticeViraEventoNoticeSoComOCodigo() throws IOException {
        AiChatController.sendEvent(emitter, new AiSseEvent.Notice(AiSseEvent.NoticeCode.QUOTA_EXCEEDED), finished);

        String frame = captureFrame();
        assertThat(frame).contains("event:notice");
        assertThat(frame).contains("{\"code\":\"QUOTA_EXCEEDED\"}");
        verify(emitter, never()).complete(); // não é terminal: o turno segue até o 'done'
    }

    @Test
    void doneViraEventoDoneComOIdDaConversa() throws IOException {
        AiChatController.sendEvent(emitter, new AiSseEvent.Done("c-8f3a"), finished);

        String frame = captureFrame();
        assertThat(frame).contains("event:done");
        assertThat(frame).contains("{\"conversationId\":\"c-8f3a\"}");
    }

    @Test
    void doneSemConversaMandaNullExplicito() throws IOException {
        // Single-turn: o front trata null e segue sem fixar conversa.
        AiChatController.sendEvent(emitter, new AiSseEvent.Done(null), finished);

        assertThat(captureFrame()).contains("{\"conversationId\":null}");
    }

    @Test
    void payloadTruncadoChegaComoSentinelaValido() throws IOException {
        // O gateway trunca payloads grandes; o sentinela precisa chegar como JSON válido para o renderer
        // mostrar "refine o pedido" em vez de quebrar num card meio-serializado.
        AiChatController.sendEvent(emitter,
                new AiSseEvent.Tool("cliente_360", ToolNature.READ, "{\"truncated\":true,\"note\":\"grande\"}"),
                finished);

        assertThat(captureFrame()).contains("\"payload\":{\"truncated\":true,\"note\":\"grande\"}");
    }

    @Test
    void naoEscreveDepoisDoFim() throws IOException {
        // Uma tool que emite APÓS timeout/disconnect daria IllegalStateException no emitter já fechado.
        finished.set(true);

        AiChatController.sendEvent(emitter, new AiSseEvent.Token("tarde demais"), finished);

        verify(emitter, never()).send(any(SseEmitter.SseEventBuilder.class));
    }

    @Test
    void falhaAoEscreverFechaEmSilencioUmaVezSo() throws IOException {
        // Cliente desconectou: não é falha do servidor. completeWithError re-despacharia em ASYNC e o handler
        // global escreveria JSON 500 no stream + log.error no Sentry a cada aba fechada.
        doThrow(new IOException("cliente sumiu")).when(emitter).send(any(SseEmitter.SseEventBuilder.class));

        AiChatController.sendEvent(emitter, new AiSseEvent.Token("oi"), finished);
        AiChatController.sendEvent(emitter, new AiSseEvent.Token("de novo"), finished);

        assertThat(finished).isTrue();
        verify(emitter).complete(); // uma vez só (o 2º já vê finished)
        verify(emitter, never()).completeWithError(any());
    }

    @Test
    void tetoDeRodadasViraEventoErrorRoundLimitEFechaNormalmente() throws IOException {
        AiChatController.failStream(emitter, new AiToolRoundLimitException("teto"), finished);

        String frame = captureFrame();
        assertThat(frame).contains("event:error");
        assertThat(frame).contains("{\"code\":\"ROUND_LIMIT\"}");
        verify(emitter).complete();
        verify(emitter, never()).completeWithError(any());
    }

    @Test
    void tetoDeRodadasEmbrulhadoAindaEhRoundLimit() throws IOException {
        // O Spring AI pode embrulhar a exceção do callback; o código não pode cair para INTERNAL por isso.
        AiChatController.failStream(emitter,
                new RuntimeException("embrulho", new AiToolRoundLimitException("teto")), finished);

        assertThat(captureFrame()).contains("{\"code\":\"ROUND_LIMIT\"}");
    }

    @Test
    void outraFalhaViraInternalSemVazarAMensagem() throws IOException {
        AiChatController.failStream(emitter, new IllegalStateException("senha do banco: hunter2"), finished);

        String frame = captureFrame();
        assertThat(frame).contains("{\"code\":\"INTERNAL\"}");
        assertThat(frame).doesNotContain("hunter2");
        verify(emitter).complete();
        verify(emitter, never()).completeWithError(any());
    }

    @Test
    void errorDepoisDoFimNaoEscreveNemFechaDeNovo() throws IOException {
        // Corrida timeout × erro × complete: o primeiro a chegar fecha; os outros não tocam no emitter.
        finished.set(true);

        AiChatController.finishWithError(emitter, AiSseEvent.ErrorCode.TIMEOUT, finished);

        verify(emitter, never()).send(any(SseEmitter.SseEventBuilder.class));
        verify(emitter, never()).complete();
    }

    @Test
    void errorFechaMesmoSeOClienteJaFoiEmbora() throws IOException {
        doThrow(new IOException("cliente sumiu")).when(emitter).send(any(SseEmitter.SseEventBuilder.class));

        AiChatController.finishWithError(emitter, AiSseEvent.ErrorCode.TIMEOUT, finished);

        verify(emitter).complete();
        verify(emitter, never()).completeWithError(any());
    }

    @Test
    void nomesDosEventosSaoOsQuatroDoContratoDeWire() {
        // O front roteia pelo campo 'event:'; renomear aqui quebra o cliente em silêncio.
        assertThat(Set.of(
                new AiSseEvent.Token("x").name(),
                new AiSseEvent.Tool("t", ToolNature.READ, "{}").name(),
                new AiSseEvent.Done(null).name(),
                new AiSseEvent.Error(AiSseEvent.ErrorCode.INTERNAL).name()))
                .containsExactlyInAnyOrder("token", "tool", "done", "error");
    }
}
