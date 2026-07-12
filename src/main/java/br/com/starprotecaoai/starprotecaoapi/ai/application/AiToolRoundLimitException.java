package br.com.starprotecaoai.starprotecaoapi.ai.application;

/**
 * Sinaliza que um turno excedeu o teto de rodadas de tool. Lançada pelo {@link GatewayToolCallback} e
 * registrada na lista {@code rethrowExceptions} do {@code ToolCallingManager} do runtime — assim ela ABORTA
 * o loop do {@code ToolCallingAdvisor} (em vez de virar texto narrado ao modelo, que é o default do Spring AI
 * 2.0 quando {@code alwaysThrow=false}). Freio duro contra loop de tool infinito (custo/DoS); os demais erros
 * de tool continuam sendo narrados normalmente.
 */
public class AiToolRoundLimitException extends RuntimeException {

    public AiToolRoundLimitException(String message) {
        super(message);
    }
}
