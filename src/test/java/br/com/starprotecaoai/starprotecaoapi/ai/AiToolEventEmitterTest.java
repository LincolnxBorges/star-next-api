package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolEventEmitter;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ToolNature;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Deduplicação de {@code notice} por turno: se o modelo tenta três tools e as três batem na quota, o front recebe
 * UM banner, não três. Os eventos {@code tool} passam todos.
 */
class AiToolEventEmitterTest {

    private final List<AiSseEvent> received = new ArrayList<>();
    private final AiToolEventEmitter emitter = AiToolEventEmitter.dedupingNotices(received::add);

    @Test
    void mesmoNoticeNoTurnoSaiUmaVezSo() {
        AiSseEvent.Notice quota = new AiSseEvent.Notice(AiSseEvent.NoticeCode.QUOTA_EXCEEDED);

        emitter.emit(quota);
        emitter.emit(quota);
        emitter.emit(quota);

        assertThat(received).containsExactly(quota);
    }

    @Test
    void eventosDeToolNaoSaoDeduplicados() {
        AiSseEvent.Tool card = new AiSseEvent.Tool("resumo_do_funil", ToolNature.READ, "{}");

        emitter.emit(card);
        emitter.emit(card);

        assertThat(received).containsExactly(card, card);
    }
}
