package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.ConverterCotacaoResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.FunnelResult;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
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
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.UUID;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Critério de aceite nº 1 de toda tool (checklist star-multitenant-review, item 10): teste 2-tenants
 * de vazamento-zero. Semeia A e B com valores ÚNICOS, invoca a tool como A e afirma ZERO de B —
 * inclusive nas somas (um total somado errado é invisível ao usuário, pior que um nome estranho).
 * Cobre os três escopos de {@code resumo_do_funil}: UNIT (MANAGER), TENANT (OWNER) e SELLER.
 *
 * <p>Deliberadamente NÃO é {@code @Transactional}: a tool roda numa thread do executor de IA (escopo
 * passado explícito), que só enxerga dados COMMITADOS — o que já exercita a independência de ThreadLocal
 * que o streaming SSE vai exigir.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class AiToolIsolationTest {

    @Autowired private TenantRepository tenantRepository;
    @Autowired private UnitRepository unitRepository;
    @Autowired private UserRepository userRepository;
    @Autowired private SellerRepository sellerRepository;
    @Autowired private CustomerRepository customerRepository;
    @Autowired private VehicleRepository vehicleRepository;
    @Autowired private QuotationRepository quotationRepository;
    @Autowired private AiToolInvocationRepository auditRepository;
    @Autowired private ToolGateway gateway;
    @Autowired private br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRegistry registry;

    private final ObjectMapper mapper = new ObjectMapper();
    private static final AtomicInteger SEQ = new AtomicInteger();

    // ---- Escopo UNIT (MANAGER): não enxerga a outra unidade nem o outro tenant ----
    @Test
    void managerUnitScopeNaoVazaOutroTenant() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Seller sellerA = seedSeller(tenantA);
        seedQuotations(tenantA, unitA, sellerA, QuotationStatus.PENDING, 3);
        seedQuotations(tenantA, unitA, sellerA, QuotationStatus.CONVERTED, 2);

        // Tenant B com valores ÚNICOS que denunciariam qualquer vazamento.
        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        Seller sellerB = seedSeller(tenantB);
        seedQuotations(tenantB, unitB, sellerB, QuotationStatus.REJECTED, 7);
        seedQuotations(tenantB, unitB, sellerB, QuotationStatus.CONVERTED, 9);

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        FunnelResult funnel = invokeFunnel(scope);

        assertThat(funnel.total()).isEqualTo(5);
        assertThat(funnel.byStatus().get("PENDING")).isEqualTo(3L);
        assertThat(funnel.byStatus().get("CONVERTED")).isEqualTo(2L);   // não 2+9
        assertThat(funnel.byStatus().get("REJECTED")).isEqualTo(0L);    // os 7 de B nunca aparecem
        assertThat(funnel.conversionRate()).isEqualTo(40.0);

        // Auditoria síncrona: exatamente 1 invocação registrada para A.
        assertThat(auditRepository.countByTenantIdAndToolName(tenantA.getId(), "resumo_do_funil"))
                .isEqualTo(1);
    }

    // ---- Escopo TENANT (OWNER): soma TODAS as unidades do tenant, mas nunca o outro tenant ----
    @Test
    void ownerTenantScopeSomaUnidadesMasNaoOutroTenant() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA1 = seedUnit(tenantA);
        UnitCtx unitA2 = seedUnit(tenantA);
        Seller sellerA = seedSeller(tenantA);
        seedQuotations(tenantA, unitA1, sellerA, QuotationStatus.PENDING, 4);
        seedQuotations(tenantA, unitA2, sellerA, QuotationStatus.PENDING, 6); // outra unidade do MESMO tenant

        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        Seller sellerB = seedSeller(tenantB);
        seedQuotations(tenantB, unitB, sellerB, QuotationStatus.PENDING, 50); // valor único gigante de B

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), null,
                ScopeKind.TENANT, newUser().getId(), "OWNER", null);
        FunnelResult funnel = invokeFunnel(scope);

        assertThat(funnel.total()).isEqualTo(10);                       // 4 + 6, as duas unidades de A
        assertThat(funnel.byStatus().get("PENDING")).isEqualTo(10L);    // nunca 60
    }

    // ---- Escopo SELLER: só as cotações do próprio vendedor, mesmo na mesma unidade ----
    @Test
    void sellerScopeVeSoAsProprias() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Seller sellerA = seedSeller(tenantA);
        Seller sellerColega = seedSeller(tenantA); // mesmo tenant/unidade, outro vendedor
        seedQuotations(tenantA, unitA, sellerA, QuotationStatus.PENDING, 4);
        seedQuotations(tenantA, unitA, sellerColega, QuotationStatus.PENDING, 5); // do colega

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "SELLER", sellerA.getId());
        FunnelResult funnel = invokeFunnel(scope);

        assertThat(funnel.total()).isEqualTo(4);                        // só as de sellerA
        assertThat(funnel.byStatus().get("PENDING")).isEqualTo(4L);     // nunca 9
    }

    // ---- converter_cotacao (DRAFT): rascunho no escopo, recusa fora dele (IDOR) e fora de APPROVED ----
    @Test
    void converterCotacaoDevolveDraftParaAprovadaNoEscopo() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        Seller seller = seedSeller(tenant);
        Quotation aprovada = seedOneQuotation(tenant, unit, seller, QuotationStatus.APPROVED);

        AiRequestScope managerScope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        ConverterCotacaoResult result = invokeConverter(managerScope, aprovada.getId());

        assertThat(result.status()).isEqualTo("draft_ready");
        assertThat(result.draft()).isNotNull();
        assertThat(result.draft().action()).isEqualTo("convert_quotation");
        assertThat(result.draft().quotationId()).isEqualTo(aprovada.getId().toString());
        assertThat(result.draft().customerName()).isEqualTo(unit.customer.getName());
        assertThat(result.draft().confirmVia()).isEqualTo("ChangeQuotationStatusDialog");
    }

    @Test
    void sellerNaoConverteCotacaoDeOutroVendedor() throws Exception {
        // IDOR: cotação APROVADA do sellerDono; um SELLER colega da MESMA unidade tenta draftar → não encontra.
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        Seller dono = seedSeller(tenant);
        Seller colega = seedSeller(tenant);
        Quotation doOutro = seedOneQuotation(tenant, unit, dono, QuotationStatus.APPROVED);

        AiRequestScope colegaScope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "SELLER", colega.getId());
        ConverterCotacaoResult result = invokeConverter(colegaScope, doOutro.getId());

        assertThat(result.status()).isEqualTo("cannot_convert");
        assertThat(result.draft()).isNull();
    }

    @Test
    void converterRecusaCotacaoNaoAprovada() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        Seller seller = seedSeller(tenant);
        Quotation pendente = seedOneQuotation(tenant, unit, seller, QuotationStatus.PENDING);

        AiRequestScope managerScope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        ConverterCotacaoResult result = invokeConverter(managerScope, pendente.getId());

        assertThat(result.status()).isEqualTo("cannot_convert");
        assertThat(result.reason()).contains("aprovadas");
    }

    private ConverterCotacaoResult invokeConverter(AiRequestScope scope, UUID quotationId) throws Exception {
        ToolResult result = gateway.invoke(scope, "converter_cotacao",
                "{\"quotationId\":\"" + quotationId + "\"}");
        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        return mapper.readValue(result.payloadJson(), ConverterCotacaoResult.class);
    }

    // ---- Guarda de autor (checklist item 2): nenhum record de params carrega identidade/escopo ----
    @Test
    void nenhumParamsRecordCarregaIdentidade() {
        var proibidos = java.util.Set.of("tenantid", "unitid", "sellerid", "userid",
                "tenant", "unit", "seller", "scope");
        assertThat(registry.all()).isNotEmpty();
        for (var tool : registry.all()) {
            for (var field : tool.paramsType().getDeclaredFields()) {
                assertThat(proibidos)
                        .as("params de '%s' não pode ter campo de identidade '%s'",
                                tool.spec().name(), field.getName())
                        .doesNotContain(field.getName().toLowerCase());
            }
        }
    }

    // ------------------------------------------------------------------ helpers de seed

    private FunnelResult invokeFunnel(AiRequestScope scope) throws Exception {
        ToolResult result = gateway.invoke(scope, "resumo_do_funil", "{\"period\":\"mes\"}");
        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        return mapper.readValue(result.payloadJson(), FunnelResult.class);
    }

    private Tenant seedTenant() {
        String slug = "t" + SEQ.incrementAndGet() + "-" + UUID.randomUUID().toString().substring(0, 8);
        User owner = newUser(); // owner_id tem FK para users(id)
        return tenantRepository.save(Tenant.builder()
                .slug(slug)
                .name("Tenant " + slug)
                .ownerId(owner.getId())
                .active(true)
                .build());
    }

    private User newUser() {
        int n = SEQ.incrementAndGet();
        return userRepository.save(User.builder()
                .email("u" + n + "-" + UUID.randomUUID().toString().substring(0, 8) + "@t.com")
                .passwordHash("x")
                .fullName("Usuário " + n)
                .active(true)
                .build());
    }

    private UnitCtx seedUnit(Tenant tenant) {
        int n = SEQ.incrementAndGet();
        Unit unit = unitRepository.save(Unit.builder()
                .tenant(tenant)
                .slug("u" + n + "-" + UUID.randomUUID().toString().substring(0, 8))
                .name("Unidade " + n)
                .active(true)
                .build());
        Customer customer = customerRepository.save(Customer.builder()
                .tenant(tenant)
                .unit(unit)
                .name("Cliente " + n)
                .email("c" + n + "-" + UUID.randomUUID().toString().substring(0, 8) + "@t.com")
                .phone("11999990000")
                .build());
        Vehicle vehicle = vehicleRepository.save(Vehicle.builder()
                .tenant(tenant)
                .unit(unit)
                .plate("A" + String.format("%06d", n % 1_000_000))
                .brand("Marca")
                .model("Modelo")
                .year("2020")
                .fipeValue(new BigDecimal("50000.00"))
                .fipeCode("001")
                .category(VehicleCategory.NORMAL)
                .usageType(UsageType.PARTICULAR)
                .build());
        return new UnitCtx(unit, customer, vehicle);
    }

    private Seller seedSeller(Tenant tenant) {
        return sellerRepository.save(Seller.builder()
                .user(newUser())
                .tenant(tenant)
                .status(SellerStatus.ACTIVE)
                .build());
    }

    private void seedQuotations(Tenant tenant, UnitCtx ctx, Seller seller, QuotationStatus status, int count) {
        for (int i = 0; i < count; i++) {
            seedOneQuotation(tenant, ctx, seller, status);
        }
    }

    private Quotation seedOneQuotation(Tenant tenant, UnitCtx ctx, Seller seller, QuotationStatus status) {
        return quotationRepository.save(Quotation.builder()
                .tenant(tenant)
                .unit(ctx.unit)
                .customer(ctx.customer)
                .vehicle(ctx.vehicle)
                .seller(seller)
                .status(status)
                .monthlyFee(new BigDecimal("100.00"))
                .adesao(new BigDecimal("200.00"))
                .adesaoComDesconto(new BigDecimal("160.00"))
                .fipeValue(new BigDecimal("50000.00"))
                .expiresAt(OffsetDateTime.now().plusDays(7))
                .build());
    }

    private record UnitCtx(Unit unit, Customer customer, Vehicle vehicle) {
    }
}
