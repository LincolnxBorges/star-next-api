package br.com.starprotecaoai.starprotecaoapi.notification.application.dto;

/**
 * Um template como ele está <b>hoje</b> na WABA do tenant, já com o veredito desta plataforma.
 *
 * <p>A listagem devolve os templates em qualquer status, e não só os aprovados, porque o operador
 * precisa saber <b>por que</b> um nome não serve: {@code PENDING} é esperar a Meta, {@code REJECTED} é
 * refazer o template, incompatível é ajustar as variáveis. Filtrar aqui daria a mesma resposta — "não
 * está na lista" — para três problemas com três soluções diferentes.
 *
 * @param parametrosDoCorpo quantas variáveis distintas o corpo pede; {@code -1} quando não foi
 *                          possível determinar (parâmetro nomeado, ou sem componente de corpo).
 * @param motivo            por que não serve; {@code null} quando serve.
 * @param aviso             ressalva que não impede o uso (hoje: categoria {@code MARKETING}).
 */
public record ApprovedWhatsAppTemplateResponse(
        String name,
        String language,
        String status,
        String category,
        int parametrosDoCorpo,
        boolean compativel,
        String motivo,
        String aviso
) {
}
