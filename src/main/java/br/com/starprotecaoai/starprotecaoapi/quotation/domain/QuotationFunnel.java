package br.com.starprotecaoai.starprotecaoapi.quotation.domain;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * O funil de cotação de um escopo num período: as cotações distribuídas pelos estágios que atravessam,
 * e a taxa de conversão que resulta disso. É o retrato de quanto do interesse vira contrato — o mesmo
 * número que o painel mostra e que a tool {@code resumo_do_funil} narra.
 *
 * <p>Valor de domínio, não DTO: não tem anotação de serialização e não é o formato de nenhuma resposta.
 * Os DTOs de borda ({@code QuotationStats} do painel e {@code FunnelResult} da tool) continuam
 * existindo e projetam daqui o que cada um publica — o {@code FunnelResult}, por exemplo, acrescenta o
 * rótulo do período, que é linguagem de conversa e não faz sentido no painel.
 *
 * <p><b>Definições</b> (as mesmas nos dois callers, que antes as repetiam):
 * <ul>
 *   <li>{@code total} — todas as cotações criadas na janela, em qualquer status</li>
 *   <li>{@code byStatus} — contagem por status, com <b>todas</b> as chaves do enum preenchidas
 *       (zeros inclusive) e em ordem de enum</li>
 *   <li>{@code conversionRate} — % de {@code CONVERTED} sobre o total, 2 casas; zero quando não há
 *       cotação no período (e não divisão por zero)</li>
 * </ul>
 */
public record QuotationFunnel(
        long total,
        Map<QuotationStatus, Long> byStatus,
        double conversionRate
) {

    /**
     * O mesmo {@code byStatus} com as chaves como {@code String}, preservando a ordem de enum.
     *
     * <p>Existe porque as duas bordas publicam o nome do enum como chave de JSON — o painel e o payload
     * da tool. Sem isto, o laço de conversão seria a única coisa a continuar duplicada entre eles.
     */
    public Map<String, Long> byStatusNames() {
        Map<String, Long> names = new LinkedHashMap<>();
        byStatus.forEach((status, count) -> names.put(status.name(), count));
        return names;
    }
}
