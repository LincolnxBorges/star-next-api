package br.com.starprotecaoai.starprotecaoapi.notification.api;

import br.com.starprotecaoai.starprotecaoapi.notification.application.service.UnsubscribeService;
import br.com.starprotecaoai.starprotecaoapi.notification.application.service.UnsubscribeService.UnsubscribePage;
import br.com.starprotecaoai.starprotecaoapi.notification.infrastructure.NotificationBranding;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletResponse;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Controller;
import org.springframework.ui.Model;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;

import java.util.Optional;
import java.util.UUID;

/**
 * Descadastro do associado dos e-mails de notificação (V55).
 *
 * <h2>Desvio deliberado do padrão da casa, não o "corrija"</h2>
 * <ul>
 *   <li><b>{@code @Controller}, não {@code @RestController}.</b> Quem abre esta URL é uma pessoa
 *       clicando no rodapé de um e-mail, num navegador. Um JSON de resposta seria o fim de linha para
 *       ela: <b>não existe área do associado</b> no front (o painel é da operadora, o funil público é
 *       anônimo), então não há tela para onde redirecionar. A página é servida aqui.</li>
 *   <li><b>Sem {@code tenantAccessValidator.validateAccess} e sem {@code @PreAuthorize}</b>, como no
 *       {@code PublicController}: a rota é {@code permitAll} ({@code /api/v1/public/**}) e não existe
 *       JWT no fluxo contra o qual validar. O escopo vem do próprio token, que é a credencial.</li>
 * </ul>
 *
 * <h2>Dois passos, e é o ponto do desenho</h2>
 * O {@code GET} apenas <b>mostra</b> a confirmação; só o {@code POST} efetiva. Com um clique único no
 * GET, todo antivírus e scanner de e-mail corporativo — que pré-carregam cada link da mensagem antes
 * de o destinatário ver — descadastrariam o associado sozinhos. O mesmo POST atende o botão nativo de
 * "cancelar inscrição" do Gmail/Outlook, que a RFC 8058 já define como POST.
 */
@Controller
@RequestMapping("/api/v1/public/notificacoes")
@RequiredArgsConstructor
@Tag(name = "Público", description = "Endpoints anônimos (sem JWT)")
public class UnsubscribeController {

    private static final String VIEW = "public/unsubscribe";

    private final UnsubscribeService unsubscribeService;

    @GetMapping("/descadastrar/{token}")
    @Operation(summary = "Página de confirmação do descadastro de e-mails (anônima, por token)")
    public String page(@PathVariable String token, Model model, HttpServletResponse response) {
        model.addAttribute("token", token);
        return render(model, response, "CONFIRMAR", parseToken(token).flatMap(unsubscribeService::preview));
    }

    @PostMapping("/descadastrar/{token}")
    @Operation(summary = "Efetiva o descadastro de e-mails (anônimo, por token)")
    public String confirm(@PathVariable String token, Model model, HttpServletResponse response) {
        model.addAttribute("token", token);
        return render(model, response, "PRONTO", parseToken(token).flatMap(unsubscribeService::unsubscribe));
    }

    /**
     * Token ilegível vira a mesma página de link inválido do token inexistente.
     *
     * <p>Por isso {@code String} no {@code @PathVariable} e não {@code UUID}: com {@code UUID}, um
     * valor malformado estoura {@code MethodArgumentTypeMismatchException} e o
     * {@code GlobalExceptionHandler} devolve <b>JSON</b> — resposta certa para a API, e inútil para o
     * navegador de quem clicou num link truncado pelo cliente de e-mail.
     */
    private static Optional<UUID> parseToken(String token) {
        try {
            return Optional.of(UUID.fromString(token.trim()));
        } catch (IllegalArgumentException e) {
            return Optional.empty();
        }
    }

    /**
     * Uma view só, com o estado no modelo — as três telas (confirmar, pronto, link inválido) dividem
     * cabeçalho, marca e rodapé, e separá-las em três arquivos triplicaria esse markup.
     *
     * <p>404 no link inválido: o status precisa dizer a verdade para quem não é navegador — o cliente
     * de e-mail que faz o POST de um clique também lê o código de resposta.
     */
    private static String render(Model model, HttpServletResponse response, String state,
                                 Optional<UnsubscribePage> page) {
        if (page.isEmpty()) {
            response.setStatus(HttpServletResponse.SC_NOT_FOUND);
            model.addAttribute("state", "INVALIDO");
            // Sem associado não há marca a aplicar: o default da plataforma é o que sobra.
            model.addAttribute("brandPrimaryColor", NotificationBranding.safePrimaryColor(null));
            return VIEW;
        }
        UnsubscribePage data = page.get();
        // Já estava descadastrado: mostrar "Pronto" em vez do botão evita pedir uma confirmação que
        // não tem efeito nenhum.
        model.addAttribute("state", data.optedOut() ? "PRONTO" : state);
        model.addAttribute("brandName", data.brandName());
        model.addAttribute("brandLogoUrl", data.brandLogoUrl());
        model.addAttribute("brandPrimaryColor", data.brandPrimaryColor());
        model.addAttribute("recipientEmail", data.recipientEmail());
        return VIEW;
    }
}
