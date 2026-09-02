package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.financial.domain.DateRange;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * Responde "qual é a posição financeira?" — a única implementação dessa aritmética no projeto.
 *
 * <p>Antes, as mesmas regras (CANCELADO fora dos totais, RECEITA+PAGO = recebido, PENDENTE|VENCIDO = a
 * receber, VENCIDO = inadimplência) estavam copiadas em três lugares: {@code FinancialEntryService},
 * {@code SaudeFinanceiraTool} e {@code Cliente360Tool}. A causa era a forma da interface do
 * repositório: {@code List<Object[]>} obriga cada caller a interpretar as linhas, e interpretar linha
 * é meio caminho para recalcular o total. Com a projeção tipada e este módulo, o repositório volta a
 * ser detalhe de implementação e a regra passa a ter um dono.
 *
 * <p><b>O escopo chega resolvido.</b> Os métodos recebem {@code unitId} e um {@code sellerId} que já
 * veio pronto — o módulo não conhece {@code TenantRole}, {@code CustomUserDetails} nem
 * {@code SellerRepository}. Quem traduz identidade em escopo é o {@code FinancialEntryService}
 * (caminho REST) e o {@code AiScopeFactory} (caminho das tools). Isso não é preciosismo: o
 * {@code AiArchitectureTest} proíbe classes de {@code ai..} de dependerem de
 * {@code TenantContextHolder}/{@code SecurityContextHolder}, porque ThreadLocal retorna null em
 * streaming SSE — um módulo de leitura que resolvesse escopo sozinho seria inútil para as tools.
 *
 * <p>Os parâmetros são soltos de propósito, e não um record de escopo próprio: o
 * {@code docs/plans/2026-09-01-datascope-deduplicacao-design.md} vai criar o {@code DataScope} em
 * {@code shared} e deletar o {@code EffectiveScope} (decisão 9). Um terceiro record de escopo aqui
 * recriaria, no nível do tipo, a duplicação que aquele trabalho remove. Quando o {@code DataScope}
 * existir, estes dois métodos passam a recebê-lo.
 *
 * <p><b>Escopo por UNIDADE.</b> Não há agregação tenant-wide: uma visão consolidada da operadora
 * somaria unidades e é decisão de produto em aberto.
 */
@Service
@RequiredArgsConstructor
public class FinancialPositionService {

    private final FinancialEntryRepository financialEntryRepository;

    /**
     * Posição da unidade numa janela de <b>vencimento</b> — é o {@code dueDate} que define o período,
     * não o pagamento: é assim que o painel conta o mês.
     *
     * @param sellerId vendedor já resolvido; {@code null} significa <b>a unidade inteira</b> (o escopo
     *                 de OWNER/ADMIN/MANAGER), não "sem escopo"
     */
    @Transactional(readOnly = true)
    public FinancialPosition ofUnit(UUID unitId, UUID sellerId, DateRange janela) {
        Objects.requireNonNull(unitId, "unitId é obrigatório");
        Objects.requireNonNull(janela, "janela é obrigatória");

        List<FinancialAggregateRow> rows = sellerId != null
                ? financialEntryRepository.aggregateByUnitAndSeller(
                        unitId, sellerId, janela.start(), janela.end())
                : financialEntryRepository.aggregateByUnit(unitId, janela.start(), janela.end());

        return accumulate(rows);
    }

    /**
     * Posição acumulada de <b>um associado</b>, sem janela — é um retrato da vida inteira do cliente
     * com a operadora, não um recorte de período.
     *
     * @param sellerId vendedor já resolvido; {@code null} = a unidade inteira
     */
    @Transactional(readOnly = true)
    public FinancialPosition ofCustomer(UUID unitId, UUID customerId, UUID sellerId) {
        Objects.requireNonNull(unitId, "unitId é obrigatório");
        Objects.requireNonNull(customerId, "customerId é obrigatório");

        List<FinancialAggregateRow> rows = sellerId != null
                ? financialEntryRepository.aggregateByCustomerAndSeller(unitId, customerId, sellerId)
                : financialEntryRepository.aggregateByCustomer(unitId, customerId);

        return accumulate(rows);
    }

    /**
     * O único lugar do projeto onde linha de agregação vira total.
     *
     * <p>É de propósito que seja um método só: se um dia {@code VENCIDO} deixar de ser coluna e virar
     * predicado sobre {@code dueDate}, é aqui — e só aqui — que a mudança acontece.
     */
    private static FinancialPosition accumulate(List<FinancialAggregateRow> rows) {
        Map<FinancialEntryStatus, BigDecimal> byStatus = zeroed(FinancialEntryStatus.values());
        Map<FinancialDirection, BigDecimal> byDirection = zeroed(FinancialDirection.values());

        BigDecimal totalReceitas = BigDecimal.ZERO;
        BigDecimal totalDespesas = BigDecimal.ZERO;
        BigDecimal aReceber = BigDecimal.ZERO;
        BigDecimal vencido = BigDecimal.ZERO;
        long count = 0;

        for (FinancialAggregateRow row : rows) {
            FinancialEntryStatus status = row.status();
            FinancialDirection direction = row.direction();
            BigDecimal total = row.total();

            // count e byStatus contam tudo — inclusive CANCELADO, que existe e precisa ser visível.
            count += row.count();
            byStatus.merge(status, total, BigDecimal::add);

            // A partir daqui, CANCELADO fica fora: é valor que não entrou nem vai entrar no caixa.
            if (status == FinancialEntryStatus.CANCELADO) {
                continue;
            }
            byDirection.merge(direction, total, BigDecimal::add);

            if (direction == FinancialDirection.RECEITA) {
                if (status == FinancialEntryStatus.PAGO) {
                    totalReceitas = totalReceitas.add(total);
                }
                if (status == FinancialEntryStatus.PENDENTE || status == FinancialEntryStatus.VENCIDO) {
                    aReceber = aReceber.add(total);
                }
                if (status == FinancialEntryStatus.VENCIDO) {
                    vencido = vencido.add(total);
                }
            } else if (status == FinancialEntryStatus.PAGO) {
                totalDespesas = totalDespesas.add(total);
            }
        }

        return new FinancialPosition(
                totalReceitas,
                totalDespesas,
                totalReceitas.subtract(totalDespesas),
                aReceber,
                vencido,
                byStatus,
                byDirection,
                count);
    }

    /** Mapa com todas as chaves do enum já zeradas — quem consome nunca vê chave ausente. */
    private static <E extends Enum<E>> Map<E, BigDecimal> zeroed(E[] values) {
        Map<E, BigDecimal> map = new EnumMap<>(values[0].getDeclaringClass());
        for (E value : values) {
            map.put(value, BigDecimal.ZERO);
        }
        return map;
    }
}
