package br.com.starprotecaoai.starprotecaoapi.financial.application.service;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DateRange;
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
 * <p><b>O escopo chega resolvido</b>, num {@link DataScope} montado na borda — pelo
 * {@code DataScopeResolver} no caminho REST, pelo {@code AiScopeFactory} no caminho das tools. Este
 * módulo não conhece {@code TenantRole}, {@code CustomUserDetails} nem {@code SellerRepository}:
 * se conhecesse, seria inalcançável pelas tools, que rodam sem principal HTTP — e foi exatamente
 * essa barreira que fez a aritmética ser copiada em vez de reusada.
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
     * @param scope  recorte de quem pergunta; sem vendedor, é a unidade inteira
     * @param janela janela de vencimento
     */
    @Transactional(readOnly = true)
    public FinancialPosition ofUnit(DataScope scope, DateRange janela) {
        UUID unitId = requireUnit(scope);
        Objects.requireNonNull(janela, "janela é obrigatória");

        List<FinancialAggregateRow> rows = scope.isSellerScoped()
                ? financialEntryRepository.aggregateByUnitAndSeller(
                        unitId, scope.sellerId(), janela.start(), janela.end())
                : financialEntryRepository.aggregateByUnit(unitId, janela.start(), janela.end());

        return accumulate(rows);
    }

    /**
     * Posição acumulada de <b>um associado</b>, sem janela — é um retrato da vida inteira do cliente
     * com a operadora, não um recorte de período.
     *
     * @param scope      recorte de quem pergunta; sem vendedor, é a unidade inteira
     * @param customerId associado consultado
     */
    @Transactional(readOnly = true)
    public FinancialPosition ofCustomer(DataScope scope, UUID customerId) {
        UUID unitId = requireUnit(scope);
        Objects.requireNonNull(customerId, "customerId é obrigatório");

        List<FinancialAggregateRow> rows = scope.isSellerScoped()
                ? financialEntryRepository.aggregateByCustomerAndSeller(unitId, customerId, scope.sellerId())
                : financialEntryRepository.aggregateByCustomer(unitId, customerId);

        return accumulate(rows);
    }

    /**
     * Este módulo é unit-scoped (ver o javadoc da classe): um escopo TENANT aqui é bug de chamador,
     * não "some tudo" — falha alto em vez de agregar unidades silenciosamente.
     */
    private static UUID requireUnit(DataScope scope) {
        Objects.requireNonNull(scope, "scope é obrigatório");
        if (scope.unitId() == null) {
            throw new IllegalArgumentException(
                    "posição financeira exige escopo de unidade (não há agregação tenant-wide)");
        }
        return scope.unitId();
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
