package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Params;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Result;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Tool;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.service.FinancialPositionService;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;
import org.springframework.data.jpa.domain.Specification;

import java.math.BigDecimal;
import java.util.EnumMap;
import java.time.OffsetDateTime;
import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * cliente_360: resolve por customerId (exato), nº de contrato ou nome/CPF/telefone; desambigua quando casa vários; agrega histórico + posição
 * financeira. Isolamento via escopo (aqui os repositórios são mockados — a asserção de escopo real vive no
 * teste de isolamento 2-tenants).
 */
@ExtendWith(MockitoExtension.class)
class Cliente360ToolTest {

    @Mock CustomerRepository customerRepository;
    @Mock QuotationRepository quotationRepository;
    @Mock ContractRepository contractRepository;
    @Mock SinistroRepository sinistroRepository;
    @Mock FinancialPositionService financialPositionService;

    private static final UUID UNIT = UUID.randomUUID();

    private Cliente360Tool tool() {
        return new Cliente360Tool(customerRepository, quotationRepository, contractRepository,
                sinistroRepository, financialPositionService);
    }

    private DataScope gestao() {
        return new DataScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
    }

    private Customer customer(String name, String cpf) {
        Customer c = mock(Customer.class);
        lenient().when(c.getId()).thenReturn(UUID.randomUUID());
        lenient().when(c.getName()).thenReturn(name);
        lenient().when(c.getCpf()).thenReturn(cpf);
        lenient().when(c.getPhone()).thenReturn("5511999");
        lenient().when(c.getEmail()).thenReturn("c@x.com");
        lenient().when(c.getDeletedAt()).thenReturn(null);
        lenient().when(c.getCreatedAt()).thenReturn(OffsetDateTime.parse("2026-07-01T10:00:00Z"));
        return c;
    }

    @Test
    void resolvidoUnicoMontaHistoricoComPosicaoFinanceira() {
        Customer c = customer("João Motorista", "11122233344");
        when(customerRepository.searchByUnitId(eq(UNIT), eq("João"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(c)));
        // Sem cotações/contratos/sinistros neste teste — foca na resolução + financeiro.
        when(quotationRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(contractRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(sinistroRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        // A conta é do FinancialPositionService (testada lá); aqui o que importa é a PROJEÇÃO —
        // que a tool leve recebido/aReceber/vencido para os campos certos do payload do modelo.
        when(financialPositionService.ofCustomer(any(), any(UUID.class))).thenReturn(
                new FinancialPosition(
                        new BigDecimal("300"), BigDecimal.ZERO, new BigDecimal("300"),
                        new BigDecimal("200"), new BigDecimal("120"),
                        new EnumMap<>(FinancialEntryStatus.class),
                        new EnumMap<>(FinancialDirection.class), 3));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("João", null));

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().name()).isEqualTo("João Motorista");
        assertThat(r.cliente().financeiro().recebido()).isEqualByComparingTo("300");
        assertThat(r.cliente().financeiro().aReceber()).isEqualByComparingTo("200"); // 120 vencido + 80 pendente
        assertThat(r.cliente().financeiro().vencido()).isEqualByComparingTo("120");
        assertThat(r.cliente().quotations()).isEmpty();
    }

    @Test
    void variosMatchesDevolveCandidatos() {
        // Construir os mocks ANTES do when(...) — chamar customer() (que stuba) dentro do thenReturn quebra o stubbing.
        Customer ana = customer("Ana Silva", "1");
        Customer bia = customer("Bia Silva", "2");
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Silva"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(ana, bia)));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Silva", null));

        assertThat(r.status()).isEqualTo("needs_disambiguation");
        assertThat(r.candidates()).hasSize(2);
        assertThat(r.cliente()).isNull();
    }

    @Test
    void nenhumMatchNotFound() {
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Zzz"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Zzz", null));

        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void queryVaziaNotFound() {
        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("  ", null));
        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void softDeletedNaoConta() {
        Customer deleted = customer("Fantasma", "9");
        when(deleted.getDeletedAt()).thenReturn(OffsetDateTime.parse("2026-06-01T00:00:00Z"));
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Fantasma"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(deleted)));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Fantasma", null));

        assertThat(r.status()).isEqualTo("not_found");
    }

    // ---- resolução por customerId (exata — fim do loop do seletor) e por nº de contrato ----

    /** Histórico vazio + financeiro zerado: o suficiente para o desfecho "ok". */
    private void stubEmptyHistory() {
        when(quotationRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(contractRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        // lenient: o teste de sinistro-por-contrato sobrescreve este stub com a lista dele.
        lenient().when(sinistroRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));
        when(financialPositionService.ofCustomer(any(), any(UUID.class))).thenReturn(
                new FinancialPosition(BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO, BigDecimal.ZERO,
                        BigDecimal.ZERO, new EnumMap<>(FinancialEntryStatus.class),
                        new EnumMap<>(FinancialDirection.class), 0));
    }

    private DataScope seller(UUID sellerId) {
        return new DataScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, sellerId);
    }

    private Contract contract(String number, Customer owner, UUID sellerId) {
        Contract c = mock(Contract.class);
        lenient().when(c.getContractNumber()).thenReturn(number);
        lenient().when(c.getCustomer()).thenReturn(owner);
        Seller s = mock(Seller.class);
        lenient().when(s.getId()).thenReturn(sellerId);
        lenient().when(c.getSeller()).thenReturn(s);
        return c;
    }

    @Test
    void customerIdResolveExatoSemBuscaPorTermo() {
        // Regressão do smoke: dois "Status Test" com o mesmo telefone e sem CPF — o seletor reenviava por
        // telefone, casava os dois de novo e reaparecia em loop. Com o id não há o que desambiguar.
        Customer c = customer("Status Test", null);
        UUID id = c.getId();
        when(customerRepository.findByIdAndUnitId(id, UNIT)).thenReturn(Optional.of(c));
        stubEmptyHistory();

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(),
                new Cliente360Params("Status Test", id.toString()));

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().customerId()).isEqualTo(id.toString());
        verify(customerRepository, never()).searchByUnitId(any(), any(), any());
    }

    @Test
    void customerIdForaDaUnidadeNotFound() {
        UUID id = UUID.randomUUID();
        when(customerRepository.findByIdAndUnitId(id, UNIT)).thenReturn(Optional.empty());

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params(null, id.toString()));

        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void customerIdSoftDeletedNotFound() {
        Customer deleted = customer("Fantasma", "9");
        when(deleted.getDeletedAt()).thenReturn(OffsetDateTime.parse("2026-06-01T00:00:00Z"));
        when(customerRepository.findByIdAndUnitId(deleted.getId(), UNIT)).thenReturn(Optional.of(deleted));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(),
                new Cliente360Params(null, deleted.getId().toString()));

        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void customerIdInvalidoNotFoundSemTocarBanco() {
        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params(null, "nao-e-uuid"));

        assertThat(r.status()).isEqualTo("not_found");
        verifyNoInteractions(customerRepository, contractRepository);
    }

    @Test
    void numeroDeContratoResolveODonoESinistroTrazONumeroDoContrato() {
        // "Esse contrato tem sinistro?" — o modelo lembra o nº do contrato; o 360 precisa achar o dono por ele
        // e dizer a QUAL contrato cada sinistro pertence.
        Customer dono = customer("Fábio Junqueira", "123");
        Contract contrato = contract("2026-0016", dono, UUID.randomUUID());
        when(contractRepository.findByContractNumberAndUnitId("2026-0016", UNIT)).thenReturn(Optional.of(contrato));
        stubEmptyHistory();
        Sinistro sin = mock(Sinistro.class);
        when(sin.getId()).thenReturn(UUID.randomUUID());
        when(sin.getClaimNumber()).thenReturn("SIN-2026-0001");
        when(sin.getStatus()).thenReturn(SinistroStatus.EM_ANALISE);
        when(sin.getContract()).thenReturn(contrato);
        when(sinistroRepository.findAll(any(Specification.class), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(sin)));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params(" 2026-0016 ", null));

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().name()).isEqualTo("Fábio Junqueira");
        assertThat(r.cliente().sinistros()).singleElement().satisfies(ref -> {
            assertThat(ref.claimNumber()).isEqualTo("SIN-2026-0001");
            assertThat(ref.contractNumber()).isEqualTo("2026-0016");
        });
        verify(customerRepository, never()).searchByUnitId(any(), any(), any());
    }

    @Test
    void numeroDeContratoDeOutroVendedorCaiNaBuscaPorTermo() {
        // SELLER não enxerga contrato de colega: responde como inexistente (busca LIKE vazia), sem vazar o dono.
        UUID eu = UUID.randomUUID();
        Customer dono = customer("Fábio Junqueira", "123");
        Contract doColega = contract("2026-0016", dono, UUID.randomUUID());
        when(contractRepository.findByContractNumberAndUnitId("2026-0016", UNIT)).thenReturn(Optional.of(doColega));
        when(customerRepository.searchByUnitId(eq(UNIT), eq("2026-0016"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        Cliente360Result r = (Cliente360Result) tool().execute(seller(eu), new Cliente360Params("2026-0016", null));

        assertThat(r.status()).isEqualTo("not_found");
        assertThat(r.message()).doesNotContain("Fábio");
    }

    @Test
    void numeroDeContratoDoProprioVendedorResolve() {
        UUID eu = UUID.randomUUID();
        Customer dono = customer("Fábio Junqueira", "123");
        Contract meu = contract("2026-0016", dono, eu);
        when(contractRepository.findByContractNumberAndUnitId("2026-0016", UNIT)).thenReturn(Optional.of(meu));
        stubEmptyHistory();

        Cliente360Result r = (Cliente360Result) tool().execute(seller(eu), new Cliente360Params("2026-0016", null));

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().name()).isEqualTo("Fábio Junqueira");
    }

    @Test
    void numeroComFormatoDeContratoSemContratoCaiNaBuscaPorTermo() {
        // Telefone "9999-1234" tem o formato de nº de contrato — sem contrato, segue a busca normal.
        Customer c = customer("Maria", null);
        when(contractRepository.findByContractNumberAndUnitId("9999-1234", UNIT)).thenReturn(Optional.empty());
        when(customerRepository.searchByUnitId(eq(UNIT), eq("9999-1234"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(c)));
        stubEmptyHistory();

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("9999-1234", null));

        assertThat(r.status()).isEqualTo("ok");
        assertThat(r.cliente().name()).isEqualTo("Maria");
    }
}
