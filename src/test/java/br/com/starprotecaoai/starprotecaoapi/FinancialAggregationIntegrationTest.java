package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialAggregateRow;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.entity.Quotation;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.enums.QuotationStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.enums.SellerStatus;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.repository.SellerRepository;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.entity.Vehicle;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.UsageType;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.enums.VehicleCategory;
import br.com.starprotecaoai.starprotecaoapi.vehicle.domain.repository.VehicleRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * As quatro agregações do financeiro contra o Postgres de verdade — nenhuma delas era executada em
 * teste algum antes deste.
 *
 * <p>O que só um teste de integração pega: (1) a projeção {@code select new FinancialAggregateRow(...)}
 * compila e o Hibernate casa {@code sum(amount)} com {@code BigDecimal} e {@code count(fe)} com o
 * {@code long} do record; (2) o {@code group by} devolve uma linha por par (status, direction);
 * (3) as variantes escopadas por vendedor e por associado atravessam o {@code contract} de fato,
 * excluindo o que é de outro; (4) a janela de vencimento é meio-aberta.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class FinancialAggregationIntegrationTest {

    private static final AtomicInteger SEQ = new AtomicInteger();

    @Autowired private TenantRepository tenantRepository;
    @Autowired private UnitRepository unitRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private SellerRepository sellerRepository;
    @Autowired private QuotationRepository quotationRepository;
    @Autowired private ContractRepository contractRepository;
    @Autowired private FinancialEntryRepository financialEntryRepository;

    private Tenant tenant;
    private Unit unit;
    private Contract contractA;
    private Contract contractB;

    private final OffsetDateTime base = OffsetDateTime.now().truncatedTo(java.time.temporal.ChronoUnit.DAYS);

    @BeforeEach
    void setUp() {
        User owner = newUser("owner");
        tenant = tenantRepository.save(Tenant.builder()
                .slug(uniq("agg")).name("Agg Tenant").ownerId(owner.getId()).active(true).build());
        unit = unitRepository.save(Unit.builder()
                .tenant(tenant).slug(uniq("agg-u")).name("Unidade Agg").active(true).build());

        contractA = newContract("Maria Associada");
        contractB = newContract("Pedro Associado");
    }

    // --- agregação por unidade ---

    @Test
    void aggregatesByUnitGroupingStatusAndDirectionWithSumAndCount() {
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "1000.00", base);
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "300.00", base);
        entry(contractB, FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "150.00", base);
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.DESPESA, "400.00", base);

        List<FinancialAggregateRow> rows = financialEntryRepository.aggregateByUnit(
                unit.getId(), base.minusDays(1), base.plusDays(1));

        assertThat(rows).hasSize(3);
        assertThat(find(rows, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA).total())
                .isEqualByComparingTo("1300.00");
        assertThat(find(rows, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA).count()).isEqualTo(2);
        assertThat(find(rows, FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA).total())
                .isEqualByComparingTo("150.00");
        assertThat(find(rows, FinancialEntryStatus.PAGO, FinancialDirection.DESPESA).total())
                .isEqualByComparingTo("400.00");
    }

    @Test
    void aggregateByUnitIncludesEntriesWithoutContract() {
        // Lançamento avulso: contract_id é nulável (V37:5) e o endpoint de criação permite. A agregação
        // por unidade não faz join em contract, então ele TEM de aparecer no caixa da unidade.
        entry(null, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "70.00", base);

        List<FinancialAggregateRow> rows = financialEntryRepository.aggregateByUnit(
                unit.getId(), base.minusDays(1), base.plusDays(1));

        assertThat(find(rows, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA).total())
                .isEqualByComparingTo("70.00");
    }

    @Test
    void dueDateWindowIsHalfOpen() {
        entry(contractA, FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "10.00", base);
        entry(contractA, FinancialEntryStatus.PENDENTE, FinancialDirection.RECEITA, "20.00", base.plusDays(1));

        List<FinancialAggregateRow> rows = financialEntryRepository.aggregateByUnit(
                unit.getId(), base, base.plusDays(1));

        // start entra, end fica de fora
        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).total()).isEqualByComparingTo("10.00");
    }

    @Test
    void aggregateByUnitAndSellerSeesOnlyTheOwnContracts() {
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "1000.00", base);
        entry(contractB, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "555.00", base);

        List<FinancialAggregateRow> rows = financialEntryRepository.aggregateByUnitAndSeller(
                unit.getId(), contractA.getSeller().getId(), base.minusDays(1), base.plusDays(1));

        assertThat(rows).hasSize(1);
        assertThat(rows.get(0).total()).isEqualByComparingTo("1000.00");
    }

    // --- agregação por associado ---

    @Test
    void aggregatesByCustomerAcrossEveryPeriod() {
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "300.00", base.minusYears(2));
        entry(contractA, FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA, "120.00", base);
        entry(contractB, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "999.00", base);

        List<FinancialAggregateRow> rows = financialEntryRepository.aggregateByCustomer(
                unit.getId(), contractA.getCustomer().getId());

        // Sem janela: o lançamento de dois anos atrás entra. O do outro associado, não.
        assertThat(rows).hasSize(2);
        assertThat(find(rows, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA).total())
                .isEqualByComparingTo("300.00");
        assertThat(find(rows, FinancialEntryStatus.VENCIDO, FinancialDirection.RECEITA).total())
                .isEqualByComparingTo("120.00");
    }

    @Test
    void aggregateByCustomerAndSellerRequiresBoth() {
        entry(contractA, FinancialEntryStatus.PAGO, FinancialDirection.RECEITA, "300.00", base);

        // O vendedor do contrato B não vê o associado do contrato A, mesmo passando o customer certo.
        List<FinancialAggregateRow> outro = financialEntryRepository.aggregateByCustomerAndSeller(
                unit.getId(), contractA.getCustomer().getId(), contractB.getSeller().getId());
        assertThat(outro).isEmpty();

        List<FinancialAggregateRow> dono = financialEntryRepository.aggregateByCustomerAndSeller(
                unit.getId(), contractA.getCustomer().getId(), contractA.getSeller().getId());
        assertThat(dono).hasSize(1);
        assertThat(dono.get(0).total()).isEqualByComparingTo("300.00");
    }

    // --- fixtures ---

    private static FinancialAggregateRow find(List<FinancialAggregateRow> rows,
                                              FinancialEntryStatus status, FinancialDirection direction) {
        return rows.stream()
                .filter(r -> r.status() == status && r.direction() == direction)
                .findFirst()
                .orElseThrow(() -> new AssertionError("sem linha para " + status + "/" + direction));
    }

    private void entry(Contract contract, FinancialEntryStatus status, FinancialDirection direction,
                       String amount, OffsetDateTime dueDate) {
        financialEntryRepository.save(FinancialEntry.builder()
                .tenant(tenant).unit(unit).contract(contract)
                .type(direction == FinancialDirection.RECEITA
                        ? FinancialEntryType.MENSALIDADE
                        : FinancialEntryType.OUTRA_DESPESA)
                .direction(direction).status(status)
                .amount(new BigDecimal(amount)).dueDate(dueDate)
                .build());
    }

    private Contract newContract(String customerName) {
        int n = SEQ.incrementAndGet();
        Customer customer = customerRepository.save(Customer.builder()
                .tenant(tenant).unit(unit).name(customerName)
                .email(uniq("c") + "@t.com").phone("1199999" + String.format("%04d", n % 10_000)).build());
        Vehicle vehicle = vehicleRepository.save(Vehicle.builder()
                .tenant(tenant).unit(unit).plate("G" + String.format("%06d", n % 1_000_000))
                .brand("Marca").model("Modelo").year("2020")
                .fipeValue(new BigDecimal("50000.00")).fipeCode("001")
                .category(VehicleCategory.NORMAL).usageType(UsageType.PARTICULAR).build());
        Seller seller = sellerRepository.save(Seller.builder()
                .user(newUser("seller")).tenant(tenant).status(SellerStatus.ACTIVE).build());
        Quotation quotation = quotationRepository.save(Quotation.builder()
                .tenant(tenant).unit(unit).customer(customer).vehicle(vehicle).seller(seller)
                .status(QuotationStatus.CONVERTED)
                .monthlyFee(new BigDecimal("189.90")).participationAmount(new BigDecimal("200.00"))
                .adhesionFeeDiscounted(new BigDecimal("160.00")).fipeValue(new BigDecimal("50000.00"))
                .expiresAt(OffsetDateTime.now().plusDays(7)).build());
        return contractRepository.save(Contract.builder()
                .tenant(tenant).unit(unit).quotation(quotation).customer(customer)
                .vehicle(vehicle).seller(seller)
                .contractNumber("2026-" + String.format("%04d", n % 10_000))
                .startedAt(OffsetDateTime.now()).build());
    }

    private User newUser(String prefix) {
        return userRepository.save(User.builder()
                .email(uniq(prefix) + "@t.com").passwordHash("x").fullName("Fixture " + prefix).build());
    }

    private static String uniq(String prefix) {
        return prefix + "-" + UUID.randomUUID().toString().substring(0, 8);
    }
}
