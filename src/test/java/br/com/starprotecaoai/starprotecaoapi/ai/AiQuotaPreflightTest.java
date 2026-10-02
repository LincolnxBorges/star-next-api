package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.AiQuotaGuard;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiSseEvent;
import br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolCallbackFactory;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ConversationStore;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.infrastructure.SpringAiAssistantRuntime;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import org.junit.jupiter.api.Test;
import org.springframework.ai.chat.model.ChatModel;

import java.util.List;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Tenant que JÁ está acima da quota no início do turno não chega ao modelo: o runtime responde direto com o
 * banner ({@code notice}), a mensagem fixa e o {@code done}. Sem isso, cada mensagem gastava tokens só para o
 * modelo narrar a recusa que o gateway daria na primeira tool.
 */
class AiQuotaPreflightTest {

    private final ChatModel chatModel = mock(ChatModel.class);
    private final AiToolCallbackFactory callbackFactory = mock(AiToolCallbackFactory.class);
    private final ConversationStore conversationStore = mock(ConversationStore.class);
    private final AiQuotaGuard quotaGuard = mock(AiQuotaGuard.class);

    private final SpringAiAssistantRuntime runtime =
            new SpringAiAssistantRuntime(chatModel, callbackFactory, conversationStore, quotaGuard);

    private final AiRequestScope scope = new AiRequestScope(
            UUID.randomUUID(), UUID.randomUUID(), ScopeKind.UNIT, UUID.randomUUID(), "MANAGER", null);

    @Test
    void acimaDaQuotaRespondeSemChamarOModelo() {
        when(quotaGuard.isExceeded(scope)).thenReturn(true);

        List<AiSseEvent> events = runtime.stream(scope, "c-1", "como está o funil?").collectList().block();

        assertThat(events).containsExactly(
                new AiSseEvent.Notice(AiSseEvent.NoticeCode.QUOTA_EXCEEDED),
                new AiSseEvent.Token(AiQuotaGuard.EXCEEDED_MESSAGE),
                new AiSseEvent.Done("c-1"));
        verifyNoInteractions(chatModel);
        verifyNoInteractions(callbackFactory);
        // O turno não aconteceu: gravar a recusa poluiria o contexto quando a quota liberar.
        verifyNoInteractions(conversationStore);
    }
}
