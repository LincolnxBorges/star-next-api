package br.com.starprotecaoai.starprotecaoapi.ai.application;

import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;

/**
 * Uma tool do catálogo de IA. Implementações são {@code @Component}s stateless que delegam aos MESMOS
 * services/repositories dos controllers — mas NUNCA são chamadas direto: só via {@link ToolGateway},
 * que aplica RBAC, escopo, quota, timeout e auditoria (nenhuma tool cuida da própria segurança).
 *
 * <p>Invariantes de uma tool (checklist da skill star-multitenant-review):
 * <ul>
 *   <li>{@link #paramsType()} é um record SEM campo de identidade ({@code tenantId}/{@code unitId}/
 *       {@code sellerId}) — o gateway desserializa estrito e injeta o escopo por fora.</li>
 *   <li>{@link #execute} escopa TODA query pelo {@link EffectiveScope} recebido (WHERE com
 *       {@code sellerId}/{@code unitId}/{@code tenantId}); nunca {@code findById} puro, nunca soma em memória.</li>
 * </ul>
 */
public interface AiTool {

    /** Contrato declarativo (RBAC, escopo, natureza, limites) lido pelo gateway. */
    AiToolSpec spec();

    /** Record de parâmetros de NEGÓCIO que o modelo preenche (sem identidade/escopo). */
    Class<?> paramsType();

    /**
     * Executa sobre o escopo já validado e congelado. Recebe o {@code params} já desserializado
     * (instância de {@link #paramsType()}). Retorna um objeto serializável (o payload que o modelo narra).
     * Pode lançar — o gateway captura, audita ERROR e devolve recusa genérica (fail-closed).
     */
    Object execute(EffectiveScope scope, Object params);
}
