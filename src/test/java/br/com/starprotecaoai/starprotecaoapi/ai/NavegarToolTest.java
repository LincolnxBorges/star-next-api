package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.NavegarParams;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.NavegarResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.NavegarTool;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.EffectiveScope;
import br.com.starprotecaoai.starprotecaoapi.ai.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.entity.Contract;
import br.com.starprotecaoai.starprotecaoapi.contract.domain.repository.ContractRepository;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.repository.CustomerRepository;
import br.com.starprotecaoai.starprotecaoapi.quotation.domain.repository.QuotationRepository;
import br.com.starprotecaoai.starprotecaoapi.seller.domain.entity.Seller;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.data.domain.PageImpl;
import org.springframework.data.domain.Pageable;

import java.util.List;
import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/**
 * navegar: resolve ref→id (nº de contrato/sinistro, UUID, nome) sem mutar; devolve target+id+label para o
 * front rotear. SELLER só resolve os próprios registros (contrato/sinistro/cotação); associado é por unidade.
 */
@ExtendWith(MockitoExtension.class)
class NavegarToolTest {

    @Mock ContractRepository contractRepository;
    @Mock QuotationRepository quotationRepository;
    @Mock SinistroRepository sinistroRepository;
    @Mock CustomerRepository customerRepository;

    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID SELLER = UUID.randomUUID();

    private NavegarTool tool() {
        return new NavegarTool(contractRepository, quotationRepository, sinistroRepository, customerRepository);
    }

    private EffectiveScope gestao() {
        return new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
    }

    private EffectiveScope seller() {
        return new EffectiveScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, SELLER);
    }

    private Contract contract(String number, UUID ownerSellerId) {
        Contract c = mock(Contract.class);
        lenient().when(c.getId()).thenReturn(UUID.randomUUID());
        lenient().when(c.getContractNumber()).thenReturn(number);
        Seller s = mock(Seller.class);
        lenient().when(s.getId()).thenReturn(ownerSellerId);
        lenient().when(c.getSeller()).thenReturn(s);
        return c;
    }

    @Test
    void contratoPorNumeroResolvido() {
        Contract c = contract("2026-0147", UUID.randomUUID());
        when(contractRepository.findByContractNumberAndUnitId("2026-0147", UNIT)).thenReturn(Optional.of(c));

        NavegarResult r = (NavegarResult) tool().execute(gestao(), new NavegarParams("contract", "2026-0147"));

        assertThat(r.status()).isEqualTo("resolved");
        assertThat(r.target()).isEqualTo("contract");
        assertThat(r.label()).isEqualTo("Contrato 2026-0147");
        assertThat(r.id()).isEqualTo(c.getId().toString());
    }

    @Test
    void contratoDeOutroVendedorNaoVazaParaSeller() {
        Contract alheio = contract("2026-0200", UUID.randomUUID()); // dono != SELLER
        when(contractRepository.findByContractNumberAndUnitId("2026-0200", UNIT)).thenReturn(Optional.of(alheio));

        NavegarResult r = (NavegarResult) tool().execute(seller(), new NavegarParams("contract", "2026-0200"));

        assertThat(r.status()).isEqualTo("not_found"); // mesma resposta de inexistente
    }

    @Test
    void contratoProprioResolvidoParaSeller() {
        Contract meu = contract("2026-0201", SELLER);
        when(contractRepository.findByContractNumberAndUnitId("2026-0201", UNIT)).thenReturn(Optional.of(meu));

        NavegarResult r = (NavegarResult) tool().execute(seller(), new NavegarParams("contract", "2026-0201"));

        assertThat(r.status()).isEqualTo("resolved");
    }

    @Test
    void targetInvalidoNotFound() {
        NavegarResult r = (NavegarResult) tool().execute(gestao(), new NavegarParams("relatorio", "x"));
        assertThat(r.status()).isEqualTo("not_found");
    }

    @Test
    void associadoAmbiguoDevolveOpcoes() {
        Customer a = mock(Customer.class);
        lenient().when(a.getId()).thenReturn(UUID.randomUUID());
        lenient().when(a.getName()).thenReturn("Ana Silva");
        lenient().when(a.getCpf()).thenReturn("111");
        lenient().when(a.getDeletedAt()).thenReturn(null);
        Customer b = mock(Customer.class);
        lenient().when(b.getId()).thenReturn(UUID.randomUUID());
        lenient().when(b.getName()).thenReturn("Bia Silva");
        lenient().when(b.getDeletedAt()).thenReturn(null);
        when(customerRepository.searchByUnitId(eq(UNIT), eq("Silva"), any(Pageable.class)))
                .thenReturn(new PageImpl<>(List.of(a, b)));

        NavegarResult r = (NavegarResult) tool().execute(gestao(), new NavegarParams("customer", "Silva"));

        assertThat(r.status()).isEqualTo("needs_disambiguation");
        assertThat(r.options()).hasSize(2);
        assertThat(r.options().get(0).label()).isEqualTo("Ana Silva (111)");
    }

    @Test
    void sinistroPorNumeroInexistenteNotFound() {
        when(sinistroRepository.findByClaimNumberAndUnitId("SIN-2026-9999", UNIT)).thenReturn(Optional.empty());

        NavegarResult r = (NavegarResult) tool().execute(gestao(), new NavegarParams("sinistro", "SIN-2026-9999"));

        assertThat(r.status()).isEqualTo("not_found");
    }
}
