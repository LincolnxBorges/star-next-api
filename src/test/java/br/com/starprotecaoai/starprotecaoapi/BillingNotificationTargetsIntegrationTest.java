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
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.notification.application.dto.BillingNotificationTarget;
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
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * A query de cobrança contra o Postgres de verdade.
 *
 * <p>Três coisas que só um teste de integração pega: (1) a projeção JPQL com {@code new <fqcn>(...)}
 * e literais de enum realmente compila e roda; (2) o {@code fe.contract is not null} exclui o
 * lançamento avulso — sem ele o join em {@code fe.contract.customer} não teria contra o que casar;
 * (3) a janela de um dia não varre o backlog.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class BillingNotificationTargetsIntegrationTest {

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
    private Contract contract;

    @BeforeEach
    void setUp() {
        int n = SEQ.incrementAndGet();
        User owner = userRepository.save(User.builder()
                .email("owner" + n + "-" + UUID.randomUUID().toString().substring(0, 8) + "@t.com")
                .passwordHash("x").fullName("Owner " + n).build());
        tenant = tenantRepository.save(Tenant.builder()
                .slug("bill-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Billing Tenant").ownerId(owner.getId()).active(true).build());
        unit = unitRepository.save(Unit.builder()
                .tenant(tenant).slug("bill-u-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Unidade Billing").active(true).build());
        Customer customer = customerRepository.save(Customer.builder()
                .tenant(tenant).unit(unit).name("Maria Cliente")
                .email("maria" + n + "-" + UUID.randomUUID().toString().substring(0, 8) + "@t.com")
                .phone("11999998888").build());
        Vehicle vehicle = vehicleRepository.save(Vehicle.builder()
                .tenant(tenant).unit(unit).plate("B" + String.format("%06d", n % 1_000_000))
                .brand("Marca").model("Modelo").year("2020")
                .fipeValue(new BigDecimal("50000.00")).fipeCode("001")
                .category(VehicleCategory.NORMAL).usageType(UsageType.PARTICULAR).build());
        Seller seller = sellerRepository.save(Seller.builder()
                .user(userRepository.save(User.builder()
                        .email("seller" + n + "-" + UUID.randomUUID().toString().substring(0, 8) + "@t.com")
                        .passwordHash("x").fullName("João Vendedor").build()))
                .tenant(tenant).status(SellerStatus.ACTIVE).build());
        Quotation quotation = quotationRepository.save(Quotation.builder()
                .tenant(tenant).unit(unit).customer(customer).vehicle(vehicle).seller(seller)
                .status(QuotationStatus.CONVERTED)
                .monthlyFee(new BigDecimal("189.90")).participationAmount(new BigDecimal("200.00"))
                .adhesionFeeDiscounted(new BigDecimal("160.00")).fipeValue(new BigDecimal("50000.00"))
                .expiresAt(OffsetDateTime.now().plusDays(7)).build());
        contract = contractRepository.save(Contract.builder()
                .tenant(tenant).unit(unit).quotation(quotation).customer(customer)
                .vehicle(vehicle).seller(seller).contractNumber("2026-" + String.format("%04d", n))
                .startedAt(OffsetDateTime.now()).build());
    }

    @Test
    void resolvesTheCustomerContactThroughTheContractInASingleQuery() {
        OffsetDateTime yesterday = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.DAYS);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.MENSALIDADE,
                FinancialDirection.RECEITA, yesterday.plusHours(8), contract);

        List<BillingNotificationTarget> targets = financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.VENCIDO, yesterday, yesterday.plusDays(1));

        assertThat(targets).hasSize(1);
        BillingNotificationTarget target = targets.getFirst();
        assertThat(target.customerName()).isEqualTo("Maria Cliente");
        assertThat(target.customerEmail()).isNotBlank();
        assertThat(target.customerPhone()).isEqualTo("11999998888");
        assertThat(target.contractNumber()).isEqualTo(contract.getContractNumber());
        assertThat(target.tenantId()).isEqualTo(tenant.getId());
        assertThat(target.unitId()).isEqualTo(unit.getId());
        assertThat(target.amount()).isEqualByComparingTo("189.90");
    }

    /**
     * ⚠️ O caso que motiva a janela: sem ela, a primeira execução em produção notificaria cada
     * mensalidade vencida desde sempre.
     */
    @Test
    void neverReachesTheBacklog() {
        OffsetDateTime yesterday = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.DAYS);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.MENSALIDADE,
                FinancialDirection.RECEITA, yesterday.plusHours(8), contract);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.MENSALIDADE,
                FinancialDirection.RECEITA, OffsetDateTime.now().minusDays(90), contract);

        List<BillingNotificationTarget> targets = financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.VENCIDO, yesterday, yesterday.plusDays(1));

        assertThat(targets).hasSize(1);
        assertThat(targets.getFirst().dueDate()).isBetween(yesterday, yesterday.plusDays(1));
    }

    /**
     * Lançamento avulso ({@code contract_id} nulo, V37:5) fica de fora: não há associado a quem
     * cobrar. É o que o {@code fe.contract is not null} garante.
     */
    @Test
    void ignoresStandaloneEntriesWithoutAContract() {
        OffsetDateTime yesterday = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.DAYS);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.MENSALIDADE,
                FinancialDirection.RECEITA, yesterday.plusHours(8), null);

        assertThat(financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.VENCIDO, yesterday, yesterday.plusDays(1))).isEmpty();
    }

    /** Cobrança é só mensalidade a receber: adesão e despesa não geram aviso ao associado. */
    @Test
    void ignoresOtherTypesAndDirections() {
        OffsetDateTime yesterday = OffsetDateTime.now().minusDays(1).truncatedTo(ChronoUnit.DAYS);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.ADESAO,
                FinancialDirection.RECEITA, yesterday.plusHours(8), contract);
        entry(FinancialEntryStatus.VENCIDO, FinancialEntryType.MENSALIDADE,
                FinancialDirection.DESPESA, yesterday.plusHours(8), contract);

        assertThat(financialEntryRepository.findBillingTargets(
                FinancialEntryStatus.VENCIDO, yesterday, yesterday.plusDays(1))).isEmpty();
    }

    private void entry(FinancialEntryStatus status, FinancialEntryType type,
                       FinancialDirection direction, OffsetDateTime dueDate, Contract linkedContract) {
        financialEntryRepository.save(FinancialEntry.builder()
                .tenant(tenant).unit(unit).contract(linkedContract)
                .type(type).direction(direction).status(status)
                .amount(new BigDecimal("189.90")).dueDate(dueDate).build());
    }
}
