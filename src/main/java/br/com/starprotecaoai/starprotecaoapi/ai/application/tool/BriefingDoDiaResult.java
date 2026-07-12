package br.com.starprotecaoai.starprotecaoapi.ai.application.tool;

/**
 * Retrato consolidado da operadora numa resposta — antecipa a Fase 4 (proativo). Composição de blocos já
 * escopados, cada um respeitando o papel: {@code financeiro} e {@code inadimplentesVencidas} vêm null para
 * SELLER (não vê financeiro). Blocos compactos (contagens/totais, não listas) — para o detalhe o modelo
 * sugere a tool específica ({@code oportunidades}, {@code inadimplentes}). Nomes/números vêm do JSON.
 *
 * @param funil                resumo do funil de cotações (contagem por status + taxa de conversão)
 * @param oportunidades        nº de oportunidades de fechamento retornáveis (cap por token)
 * @param oportunidadesHaMais  true se há mais oportunidades além das contabilizadas
 * @param financeiro           saúde financeira (recebido/a receber/vencido) — null para SELLER
 * @param inadimplentesVencidas total de lançamentos vencidos no escopo — null para SELLER
 * @param sinistros            sinistros em aberto no fluxo, por estágio
 */
public record BriefingDoDiaResult(
        FunnelResult funil,
        int oportunidades,
        boolean oportunidadesHaMais,
        SaudeFinanceiraResult financeiro,
        Long inadimplentesVencidas,
        SinistrosAbertos sinistros
) {

    /**
     * @param abertos             sinistros ABERTO (recém-registrados, aguardando análise)
     * @param emAnalise           sinistros EM_ANALISE (em apuração)
     * @param aguardandoPagamento sinistros APROVADO ainda não PAGO (dívida assumida a liquidar)
     */
    public record SinistrosAbertos(long abertos, long emAnalise, long aguardandoPagamento) {
    }
}
