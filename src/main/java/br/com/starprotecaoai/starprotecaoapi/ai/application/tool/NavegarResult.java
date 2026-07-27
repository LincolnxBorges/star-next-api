package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

import java.util.List;

/**
 * Resultado de {@code navegar}. O backend só RESOLVE a referência num id estável; o front mapeia
 * {@code target}+{@code id} para a rota (as rotas TanStack vivem no repo do front, não são hardcoded aqui).
 * Três desfechos: {@code resolved} (id único), {@code needs_disambiguation} (vários matches — o front lista)
 * ou {@code not_found}.
 *
 * @param status  {@code "resolved"} | {@code "needs_disambiguation"} | {@code "not_found"}
 * @param message explicação (quando not_found); null caso contrário
 * @param target  tipo resolvido (ecoa o pedido): contract | quotation | sinistro | customer
 * @param id      id estável do registro (quando resolved); null caso contrário
 * @param label   rótulo legível do alvo (quando resolved); null caso contrário
 * @param options candidatos para desambiguar (quando needs_disambiguation); null caso contrário
 */
public record NavegarResult(String status, String message, String target, String id, String label,
                            List<Option> options) {

    public static NavegarResult resolved(String target, String id, String label) {
        return new NavegarResult("resolved", null, target, id, label, null);
    }

    public static NavegarResult disambiguation(String target, List<Option> options) {
        return new NavegarResult("needs_disambiguation", null, target, null, null, options);
    }

    public static NavegarResult notFound(String message) {
        return new NavegarResult("not_found", message, null, null, null, null);
    }

    /** @param id id do candidato · @param label rótulo (nome/nº) para o usuário escolher */
    public record Option(String id, String label) {
    }
}
