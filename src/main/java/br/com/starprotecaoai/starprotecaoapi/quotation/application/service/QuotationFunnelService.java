package br.com.starprotecaoai.starprotecaoapi.quotation.application.service;

import br.com.starprotecaoai.starprotecaoapi.quotation.domain.QuotationFunnel;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationStatusCount;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DateRange;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Responde "como está o funil de cotação?" — a única implementação dessa aritmética no projeto.
 *
 * <p>Antes, a mesma conta (zeros em ordem de enum, total, taxa de conversão com o mesmo arredondamento)
 * estava copiada em dois lugares: {@code DashboardService.toQuotationStats} e
 * {@code ResumoDoFunilTool.toFunnelResult} — este último com um comentário admitindo "espelha
 * DashboardService". Só que espelhar não é herdar: quando a definição de conversão mudasse no painel, a
 * IA continuaria narrando a antiga, e é a IA que fala com o gestor.
 *
 * <p><b>O escopo chega resolvido.</b> Os parâmetros são soltos de propósito, e não um record de escopo
 * próprio — mesma decisão do {@code FinancialPositionService}: o
 * {@code docs/plans/2026-09-01-datascope-deduplicacao-design.md} vai criar o {@code DataScope} em
 * {@code shared} e deletar o {@code EffectiveScope} (decisão 9), e um terceiro record de escopo aqui
 * recriaria, no nível do tipo, a duplicação que aquele trabalho remove.
 *
 * <p>Diferente do financeiro, aqui o funil <b>tem</b> visão consolidada da operadora: o painel de
 * OWNER/ADMIN sem unidade selecionada agrega o tenant inteiro, e a tool suporta {@code ScopeKind.TENANT}.
 */
@Service
@RequiredArgsConstructor
public class QuotationFunnelService {

    private final QuotationRepository quotationRepository;

    /**
     * Funil do escopo mais estreito que os parâmetros descreverem: <b>vendedor &gt; unidade &gt;
     * operadora</b>. Era esse encadeamento que os dois callers reimplementavam.
     *
     * <p>A janela é sobre a <b>criação</b> da cotação ({@code createdAt}): o funil conta o que entrou no
     * período, não o que se moveu nele.
     *
     * @param tenantId sempre obrigatório — mesmo nos ramos que não o usam na query, não saber o tenant
     *                 de quem pergunta é bug de chamador, não "consulta sem escopo"
     * @param unitId   unidade; {@code null} significa <b>a operadora inteira</b>
     * @param sellerId vendedor já resolvido; quando presente, vence os demais — é o escopo do SELLER,
     *                 que só enxerga o próprio funil
     */
    @Transactional(readOnly = true)
    public QuotationFunnel inPeriod(UUID tenantId, UUID unitId, UUID sellerId, DateRange janela) {
        Objects.requireNonNull(tenantId, "tenantId é obrigatório");
        Objects.requireNonNull(janela, "janela é obrigatória");

        List<QuotationStatusCount> rows;
        if (sellerId != null) {
            rows = quotationRepository.countGroupedByStatusForSellerInPeriod(
                    sellerId, janela.start(), janela.end());
        } else if (unitId != null) {
            rows = quotationRepository.countGroupedByStatusForUnitInPeriod(
                    unitId, janela.start(), janela.end());
        } else {
            rows = quotationRepository.countGroupedByStatusForTenantInPeriod(
                    tenantId, janela.start(), janela.end());
        }

        return accumulate(rows);
    }

    /**
     * O único lugar do projeto onde linha de agregação vira funil.
     *
     * <p>É de propósito que seja um método só: se um dia "conversão" deixar de ser {@code CONVERTED}
     * sobre o total e passar a excluir as expiradas do denominador, é aqui — e só aqui — que muda.
     */
    private static QuotationFunnel accumulate(List<QuotationStatusCount> rows) {
        // EnumMap já itera em ordem de declaração: quem consome monta gráfico e nunca vê chave ausente.
        Map<QuotationStatus, Long> byStatus = new EnumMap<>(QuotationStatus.class);
        for (QuotationStatus status : QuotationStatus.values()) {
            byStatus.put(status, 0L);
        }

        long total = 0;
        for (QuotationStatusCount row : rows) {
            byStatus.merge(row.status(), row.count(), Long::sum);
            total += row.count();
        }

        long converted = byStatus.get(QuotationStatus.CONVERTED);
        double conversionRate = total > 0
                ? Math.round(converted * 10000.0 / total) / 100.0
                : 0.0;

        return new QuotationFunnel(total, byStatus, conversionRate);
    }
}
