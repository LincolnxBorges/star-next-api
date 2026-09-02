package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Params;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Result;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.Cliente360Tool;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.financial.application.service.FinancialPositionService;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.FinancialPosition;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialDirection;
import br.com.starprotecaoai.starprotecaoapi.financial.domain.enums.FinancialEntryStatus;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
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
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * cliente_360: resolve por nome/CPF/telefone; desambigua quando casa vários; agrega histórico + posição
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

    private EffectiveScope gestao() {
        return new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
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
        when(financialPositionService.ofCustomer(eq(UNIT), any(UUID.class), eq(null))).thenReturn(
                new FinancialPosition(
                        new BigDecimal("300"), BigDecimal.ZERO, new BigDecimal("300"),
                        new BigDecimal("200"), new BigDecimal("120"),
                        new EnumMap<>(FinancialEntryStatus.class),
                        new EnumMap<>(FinancialDirection.class), 3));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("João"));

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

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Silva"));

        assertThat(r.status()).isEqualTo("needs_disambiguation");
        assertThat(r.candidates()).hasSize(2);
        assertThat(r.cliente()).isNull();
    }

    @Test
    void nenhumMatchNotFound() {
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Zzz"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of()));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Zzz"));

        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void queryVaziaNotFound() {
        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("  "));
        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void softDeletedNaoConta() {
        Customer deleted = customer("Fantasma", "9");
        when(deleted.getDeletedAt()).thenReturn(OffsetDateTime.parse("2026-06-01T00:00:00Z"));
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Fantasma"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(deleted)));

        Cliente360Result r = (Cliente360Result) tool().execute(gestao(), new Cliente360Params("Fantasma"));

        assertThat(r.status()).isEqualTo("not_found");
    }
}
