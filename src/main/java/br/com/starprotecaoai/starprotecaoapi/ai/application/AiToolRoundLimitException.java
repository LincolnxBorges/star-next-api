package br.com.starprotecaoai.starprotecaoapi.ai.application;

/**
 * Sinaliza que um turno excedeu o teto de rodadas de tool. Lançada pelo {@link GatewayToolCallback}; ABORTA o
 * loop do {@code ToolCallingAdvisor} — freio duro contra loop de tool infinito (custo/DoS).
 *
 * <p><b>Por que aborta</b> (verificado no Spring AI 2.0.0): o {@code DefaultToolCallingManager} só captura
 * {@code ToolExecutionException}; uma {@code RuntimeException} crua lançada pelo callback escapa direto e
 * derruba o {@code Flux}. A lista {@code rethrowExceptions} configurada no runtime NÃO participa desse caminho
 * hoje — fica como garantia caso a exceção passe a chegar embrulhada numa {@code ToolExecutionException}.
 * Os demais erros de tool são narrados porque o {@code ToolGateway} já os converte em {@code ERROR} antes de
 * voltarem ao callback, não por causa do processor. No controller, vira {@code event: error} com
 * {@code ROUND_LIMIT}.
 */
public class AiToolRoundLimitException extends RuntimeException {

    public AiToolRoundLimitException(String message) {
        super(message);
    }
}
