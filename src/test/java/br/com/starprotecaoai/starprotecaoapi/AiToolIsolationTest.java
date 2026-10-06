package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Tenant;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.Unit;
import br.com.starprotecaoai.starprotecaoapi.account.domain.entity.User;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UnitRepository;
import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.UserRepository;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolGateway;
import br.com.starprotecaoai.starprotecaoapi.ai.application.ToolResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Result;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.ConverterCotacaoResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.FunnelResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.InadimplentesResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.OportunidadesResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.RegistrarPagamentoResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.SaudeFinanceiraResult;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.entity.FinancialEntry;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryType;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.repository.FinancialEntryRepository;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiInvocationOutcome;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.AiRequestScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.repository.AiToolInvocationRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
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
import com.fasterxml.jackson.datatype.jsr310.JavaTimeModule;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;

import java.math.BigDecimal;
import java.time.OffsetDateTime;
import java.util.List;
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
    @Autowired private ContractRepository contractRepository;
    @Autowired private FinancialEntryRepository financialEntryRepository;
    @Autowired private AiToolInvocationRepository auditRepository;
    @Autowired private ToolGateway gateway;
    @Autowired private br.com.starprotecaoai.starprotecaoapi.ai.application.AiToolRegistry registry;

    private final ObjectMapper mapper = new ObjectMapper().registerModule(new JavaTimeModule());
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

    // ---- oportunidades: APPROVED + PENDING a expirar, por urgência; exclui outros status e outro tenant ----
    @Test
    void oportunidadesReuneAprovadasEExpirandoNoEscopo() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Seller sellerA = seedSeller(tenantA);
        Quotation aprovada = seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.APPROVED, OffsetDateTime.now().plusDays(30));   // pronta p/ converter
        Quotation expirando = seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.PENDING, OffsetDateTime.now().plusDays(2));      // a expirar (dentro de 3d)
        seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.PENDING, OffsetDateTime.now().plusDays(10));     // pendente, mas longe → fora
        seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.REJECTED, OffsetDateTime.now().plusDays(1));     // status frio → fora
        seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.APPROVED, OffsetDateTime.now().minusDays(1));    // APROVADA já expirada → fora
        seedQuotationExpiring(tenantA, unitA, sellerA,
                QuotationStatus.PENDING, OffsetDateTime.now().minusDays(5));     // PENDENTE já expirada → fora

        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        Seller sellerB = seedSeller(tenantB);
        seedQuotationExpiring(tenantB, unitB, sellerB,
                QuotationStatus.APPROVED, OffsetDateTime.now().plusDays(1));     // outro tenant → fora

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        ToolResult r = gateway.invoke(scope, "oportunidades", "{}");
        assertThat(r.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        OportunidadesResult op = mapper.readValue(r.payloadJson(), OportunidadesResult.class);

        assertThat(op.items()).extracting(OportunidadesResult.Item::quotationId)
                .containsExactly(expirando.getId().toString(), aprovada.getId().toString()); // ordenado por urgência
        assertThat(op.retornadas()).isEqualTo(2);
        assertThat(op.maisDisponiveis()).isFalse();
    }

    @Test
    void oportunidadesSellerSoVeProprioVendedorEProprioUnidade() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit1 = seedUnit(tenant);
        UnitCtx unit2 = seedUnit(tenant);
        Seller sellerDono = seedSeller(tenant);
        Seller sellerColega = seedSeller(tenant);
        Quotation minhaNaUnit1 = seedQuotationExpiring(tenant, unit1, sellerDono,
                QuotationStatus.APPROVED, OffsetDateTime.now().plusDays(5));
        seedQuotationExpiring(tenant, unit2, sellerDono,
                QuotationStatus.APPROVED, OffsetDateTime.now().plusDays(5));      // MINHA, mas outra unidade → fora
        seedQuotationExpiring(tenant, unit1, sellerColega,
                QuotationStatus.APPROVED, OffsetDateTime.now().plusDays(5));      // mesma unidade, do colega → fora

        AiRequestScope scope = new AiRequestScope(tenant.getId(), unit1.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "SELLER", sellerDono.getId());
        ToolResult r = gateway.invoke(scope, "oportunidades", "{}");
        assertThat(r.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        OportunidadesResult op = mapper.readValue(r.payloadJson(), OportunidadesResult.class);

        assertThat(op.items()).extracting(OportunidadesResult.Item::quotationId)
                .containsExactly(minhaNaUnit1.getId().toString());               // só a minha, na minha unidade
    }

    // ---- saude_financeira: agrega no escopo, não vaza outro tenant (aritmética recebido/a receber/vencido) ----
    @Test
    void saudeFinanceiraNaoVazaOutroTenant() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.PAGO, "1000.00");
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.VENCIDO, "300.00");
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.PENDENTE, "200.00");
        seedFinancialEntry(tenantA, unitA, FinancialDirection.DESPESA, FinancialEntryStatus.PAGO, "150.00");

        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        seedFinancialEntry(tenantB, unitB, FinancialDirection.RECEITA, FinancialEntryStatus.PAGO, "99999.00");

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        ToolResult r = gateway.invoke(scope, "saude_financeira", "{\"period\":\"mes\"}");
        assertThat(r.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        SaudeFinanceiraResult s = mapper.readValue(r.payloadJson(), SaudeFinanceiraResult.class);

        assertThat(s.totalReceitas()).isEqualByComparingTo("1000.00");   // só PAGO de A, não os 99999 de B
        assertThat(s.aReceber()).isEqualByComparingTo("500.00");         // PENDENTE 200 + VENCIDO 300
        assertThat(s.vencido()).isEqualByComparingTo("300.00");
        assertThat(s.totalDespesas()).isEqualByComparingTo("150.00");
        assertThat(s.saldo()).isEqualByComparingTo("850.00");
    }

    // ---- inadimplentes: só VENCIDOS do escopo (exclui PAGO e outro tenant) ----
    @Test
    void inadimplentesListaSoVencidasDoEscopo() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.VENCIDO, "100.00");
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.VENCIDO, "200.00");
        seedFinancialEntry(tenantA, unitA, FinancialDirection.RECEITA, FinancialEntryStatus.PAGO, "500.00");

        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        seedFinancialEntry(tenantB, unitB, FinancialDirection.RECEITA, FinancialEntryStatus.VENCIDO, "999.00");

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        ToolResult r = gateway.invoke(scope, "inadimplentes", "{}");
        assertThat(r.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        // datas em ISO-8601 (não epoch), para o modelo narrar o vencimento certo
        assertThat(r.payloadJson()).containsPattern("\\d{4}-\\d{2}-\\d{2}T");
        InadimplentesResult inad = mapper.readValue(r.payloadJson(), InadimplentesResult.class);

        assertThat(inad.totalVencidas()).isEqualTo(2);                   // só as 2 VENCIDAS de A
        assertThat(inad.items()).extracting(i -> i.amount().toPlainString())
                .containsExactlyInAnyOrder("100.00", "200.00");          // nunca a PAGO nem os 999 de B
    }

    // ---- registrar_pagamento (draft): rascunho p/ PENDENTE/VENCIDO, recusa já PAGO ----
    @Test
    void registrarPagamentoDevolveDraftParaPendente() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        FinancialEntry pendente = seedFinancialEntry(tenant, unit,
                FinancialDirection.RECEITA, FinancialEntryStatus.PENDENTE, "250.00");

        AiRequestScope scope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        RegistrarPagamentoResult r = invokeRegistrar(scope, pendente.getId());

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft()).isNotNull();
        assertThat(r.draft().entryId()).isEqualTo(pendente.getId().toString());
        assertThat(r.draft().targetStatus()).isEqualTo("PAGO");
        assertThat(r.draft().amount()).isEqualByComparingTo("250.00");
        assertThat(r.draft().confirmVia()).isEqualTo("ChangeFinancialEntryStatusDialog");
    }

    @Test
    void registrarPagamentoRecusaJaPago() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        FinancialEntry pago = seedFinancialEntry(tenant, unit,
                FinancialDirection.RECEITA, FinancialEntryStatus.PAGO, "250.00");

        AiRequestScope scope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        RegistrarPagamentoResult r = invokeRegistrar(scope, pago.getId());

        assertThat(r.status()).isEqualTo("cannot_register");
        assertThat(r.draft()).isNull();
    }

    private RegistrarPagamentoResult invokeRegistrar(AiRequestScope scope, UUID entryId) throws Exception {
        ToolResult result = gateway.invoke(scope, "registrar_pagamento",
                "{\"entryId\":\"" + entryId + "\"}");
        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        return mapper.readValue(result.payloadJson(), RegistrarPagamentoResult.class);
    }

    // ---- cliente_360: resolve o associado por unidade; a agregação não vaza outra unidade/tenant ----
    @Test
    void cliente360ResolveNoEscopoNaoVazaOutroTenant() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Seller sellerA = seedSeller(tenantA);
        seedQuotations(tenantA, unitA, sellerA, QuotationStatus.APPROVED, 3); // 3 cotações do associado de A

        // Tenant B com o MESMO nome de associado e volume gigante — denunciaria qualquer vazamento.
        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        Seller sellerB = seedSeller(tenantB);
        renameCustomer(unitB.customer, unitA.customer.getName());
        seedQuotations(tenantB, unitB, sellerB, QuotationStatus.APPROVED, 20);

        AiRequestScope scope = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        Cliente360Result r = invokeCliente360(scope, unitA.customer.getName());

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().customerId()).isEqualTo(unitA.customer.getId().toString()); // o de A, não o de B
        assertThat(r.cliente().quotations()).hasSize(3);                                   // nunca 20
    }

    @Test
    void cliente360SellerVeSoOsProprios() throws Exception {
        Tenant tenant = seedTenant();
        UnitCtx unit = seedUnit(tenant);
        Seller dono = seedSeller(tenant);
        Seller colega = seedSeller(tenant);
        // Mesmo associado (ctx.customer), cotações de dois vendedores da mesma unidade.
        seedQuotations(tenant, unit, dono, QuotationStatus.APPROVED, 2);
        seedQuotations(tenant, unit, colega, QuotationStatus.APPROVED, 5);

        AiRequestScope scope = new AiRequestScope(tenant.getId(), unit.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "SELLER", dono.getId());
        Cliente360Result r = invokeCliente360(scope, unit.customer.getName());

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().quotations()).hasSize(2); // só as do próprio vendedor, nunca 7
    }

    @Test
    void cliente360PorNumeroDeContratoResolveODonoNoEscopo() throws Exception {
        // O nº é único por TENANT (uq_contract_number_tenant): o mesmo "2026-0016" existe em A e em B.
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Seller dono = seedSeller(tenantA);
        Seller colega = seedSeller(tenantA);
        seedContract(tenantA, unitA, dono, "2026-0016");

        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);
        seedContract(tenantB, unitB, seedSeller(tenantB), "2026-0016");

        AiRequestScope manager = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);
        Cliente360Result r = invokeCliente360(manager, "2026-0016");
        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().customerId()).isEqualTo(unitA.customer.getId().toString()); // o dono em A, não em B
        assertThat(r.cliente().contracts()).singleElement()
                .satisfies(c -> assertThat(c.contractNumber()).isEqualTo("2026-0016"));

        // SELLER colega: o contrato não é dele → responde como inexistente (não resolve o dono pelo nº).
        AiRequestScope sellerColega = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "SELLER", colega.getId());
        assertThat(invokeCliente360(sellerColega, "2026-0016").status()).isEqualTo("not_found");
    }

    @Test
    void cliente360PorCustomerIdNaoResolveAssociadoDeOutroTenant() throws Exception {
        Tenant tenantA = seedTenant();
        UnitCtx unitA = seedUnit(tenantA);
        Tenant tenantB = seedTenant();
        UnitCtx unitB = seedUnit(tenantB);

        AiRequestScope scopeA = new AiRequestScope(tenantA.getId(), unitA.unit.getId(),
                ScopeKind.UNIT, newUser().getId(), "MANAGER", null);

        assertThat(invokeCliente360ById(scopeA, unitA.customer.getId()).status()).isEqualTo("ok");
        // id válido de um associado de B, pedido com o escopo de A → não existe para A.
        assertThat(invokeCliente360ById(scopeA, unitB.customer.getId()).status()).isEqualTo("not_found");
    }

    private Cliente360Result invokeCliente360ById(AiRequestScope scope, UUID customerId) throws Exception {
        ToolResult result = gateway.invoke(scope, "cliente_360",
                mapper.writeValueAsString(java.util.Map.of("customerId", customerId.toString())));
        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        return mapper.readValue(result.payloadJson(), Cliente360Result.class);
    }

    private Contract seedContract(Tenant tenant, UnitCtx ctx, Seller seller, String number) {
        Quotation quotation = seedOneQuotation(tenant, ctx, seller, QuotationStatus.CONVERTED);
        return contractRepository.save(Contract.builder()
                .tenant(tenant).unit(ctx.unit).quotation(quotation).customer(ctx.customer)
                .vehicle(ctx.vehicle).seller(seller).contractNumber(number)
                .startedAt(OffsetDateTime.now()).build());
    }

    private Cliente360Result invokeCliente360(AiRequestScope scope, String query) throws Exception {
        ToolResult result = gateway.invoke(scope, "cliente_360",
                mapper.writeValueAsString(java.util.Map.of("query", query)));
        assertThat(result.outcome()).isEqualTo(AiInvocationOutcome.SUCCESS);
        return mapper.readValue(result.payloadJson(), Cliente360Result.class);
    }

    private void renameCustomer(Customer customer, String name) {
        customer.setName(name);
        customerRepository.save(customer);
    }

    // ---- /ai/capabilities: o catálogo REAL filtrado por papel — o que mata o ai-catalog.ts do front ----
    @Test
    void capabilitiesDoCatalogoRealPorPapel() {
        UUID tenant = UUID.randomUUID();
        UUID unit = UUID.randomUUID();
        java.util.function.Function<String, List<String>> toolsOf = role -> registry.availableTo(
                        new AiRequestScope(tenant, unit, ScopeKind.UNIT, UUID.randomUUID(), role,
                                "SELLER".equals(role) ? UUID.randomUUID() : null))
                .stream().map(t -> t.spec().name()).toList();

        java.util.Set<String> gestaoOnly = java.util.Set.of(
                "indice_de_sinistralidade", "registrar_pagamento", "avancar_status_sinistro");
        for (String role : List.of("OWNER", "ADMIN", "MANAGER")) {
            assertThat(toolsOf.apply(role)).as(role).hasSize(registry.all().size()).containsAll(gestaoOnly);
        }
        assertThat(toolsOf.apply("SELLER"))
                .hasSize(registry.all().size() - gestaoOnly.size())
                .doesNotContainAnyElementsOf(gestaoOnly)
                .contains("converter_cotacao", "cliente_360", "navegar");
        // Papel fora do catálogo (ex.: PLATFORM_ADMIN) não recebe nada — fail-closed.
        assertThat(toolsOf.apply("PLATFORM_ADMIN")).isEmpty();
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
        return seedQuotationExpiring(tenant, ctx, seller, status, OffsetDateTime.now().plusDays(7));
    }

    private Quotation seedQuotationExpiring(Tenant tenant, UnitCtx ctx, Seller seller, QuotationStatus status,
                                            OffsetDateTime expiresAt) {
        return quotationRepository.save(Quotation.builder()
                .tenant(tenant)
                .unit(ctx.unit)
                .customer(ctx.customer)
                .vehicle(ctx.vehicle)
                .seller(seller)
                .status(status)
                .monthlyFee(new BigDecimal("100.00"))
                .participationAmount(new BigDecimal("200.00"))
                .adhesionFeeDiscounted(new BigDecimal("160.00"))
                .fipeValue(new BigDecimal("50000.00"))
                .expiresAt(expiresAt)
                .build());
    }

    /** Lançamento financeiro SEM contrato (contract_id é nullable) — seed leve; vencimento = agora (mês atual). */
    private FinancialEntry seedFinancialEntry(Tenant tenant, UnitCtx ctx, FinancialDirection direction,
                                              FinancialEntryStatus status, String amount) {
        FinancialEntryType type = direction == FinancialDirection.RECEITA
                ? FinancialEntryType.MENSALIDADE
                : FinancialEntryType.OUTRA_DESPESA;
        return financialEntryRepository.save(FinancialEntry.builder()
                .tenant(tenant)
                .unit(ctx.unit)
                .type(type)
                .direction(direction)
                .status(status)
                .amount(new BigDecimal(amount))
                .dueDate(OffsetDateTime.now())
                .build());
    }

    private record UnitCtx(Unit unit, Customer customer, Vehicle vehicle) {
    }
}
