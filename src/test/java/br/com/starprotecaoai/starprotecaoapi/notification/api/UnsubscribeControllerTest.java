package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.UnsubscribeService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.UnsubscribeService.UnsubscribePage;
import br.com.starprotecaoai.starprotecaoapi.shared.exception.GlobalExceptionHandler;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;

import java.util.Optional;
import java.util.UUID;

import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.model;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.view;

/**
 * O contrato do endpoint público de descadastro: <b>GET mostra, POST efetiva</b>.
 *
 * <p>Standalone setup, como em {@code PublicControllerValidationTest} — este repositório não usa
 * {@code @WebMvcTest} em lugar nenhum, e o que está sob teste aqui é o roteamento GET/POST e o modelo
 * que a página consome, não o wiring de segurança.
 */
@ExtendWith(MockitoExtension.class)
class UnsubscribeControllerTest {

    private static final UUID TOKEN = UUID.randomUUID();
    private static final String PATH = "/api/v1/public/notificacoes/descadastrar/";

    @Mock private UnsubscribeService unsubscribeService;

    private MockMvc mockMvc;

    @BeforeEach
    void setUp() {
        mockMvc = MockMvcBuilders
                .standaloneSetup(new UnsubscribeController(unsubscribeService))
                .setControllerAdvice(new GlobalExceptionHandler())
                .build();
    }

    private static UnsubscribePage page(boolean optedOut) {
        return new UnsubscribePage("Operadora X", null, "#FF8800", "jo***@gmail.com", optedOut);
    }

    /**
     * O teste que justifica os dois passos: antivírus e scanner de e-mail corporativo pré-carregam
     * cada link da mensagem. Se o GET efetivasse, eles descadastrariam associados que nunca clicaram.
     */
    @Test
    void getOnlyPreviewsAndNeverUnsubscribes() throws Exception {
        when(unsubscribeService.preview(TOKEN)).thenReturn(Optional.of(page(false)));

        mockMvc.perform(get(PATH + TOKEN))
                .andExpect(status().isOk())
                .andExpect(view().name("public/unsubscribe"))
                .andExpect(model().attribute("state", "CONFIRMAR"))
                .andExpect(model().attribute("recipientEmail", "jo***@gmail.com"))
                .andExpect(model().attribute("token", TOKEN.toString()));

        verify(unsubscribeService, never()).unsubscribe(any());
    }

    @Test
    void postEffectsTheUnsubscribe() throws Exception {
        when(unsubscribeService.unsubscribe(TOKEN)).thenReturn(Optional.of(page(true)));

        mockMvc.perform(post(PATH + TOKEN))
                .andExpect(status().isOk())
                .andExpect(view().name("public/unsubscribe"))
                .andExpect(model().attribute("state", "PRONTO"));

        verify(unsubscribeService).unsubscribe(TOKEN);
    }

    /** Segundo clique: já descadastrado abre direto em "Pronto", sem pedir uma confirmação inócua. */
    @Test
    void getOnAnAlreadyOptedOutCustomerShowsTheDoneState() throws Exception {
        when(unsubscribeService.preview(TOKEN)).thenReturn(Optional.of(page(true)));

        mockMvc.perform(get(PATH + TOKEN))
                .andExpect(status().isOk())
                .andExpect(model().attribute("state", "PRONTO"));
    }

    @Test
    void unknownTokenRendersTheInvalidPageWith404() throws Exception {
        when(unsubscribeService.preview(TOKEN)).thenReturn(Optional.empty());

        mockMvc.perform(get(PATH + TOKEN))
                .andExpect(status().isNotFound())
                .andExpect(view().name("public/unsubscribe"))
                .andExpect(model().attribute("state", "INVALIDO"));
    }

    /**
     * Token truncado pelo cliente de e-mail cai na mesma página, e não num JSON de erro: quem está do
     * outro lado é um navegador. É por isso que o {@code @PathVariable} é {@code String} e não
     * {@code UUID} — com {@code UUID}, o {@code GlobalExceptionHandler} responderia 400 em JSON.
     */
    @Test
    void malformedTokenRendersTheInvalidPageInsteadOfJson() throws Exception {
        mockMvc.perform(get(PATH + "nao-e-um-uuid"))
                .andExpect(status().isNotFound())
                .andExpect(view().name("public/unsubscribe"))
                .andExpect(model().attribute("state", "INVALIDO"));

        verifyNoInteractions(unsubscribeService);
    }
}
