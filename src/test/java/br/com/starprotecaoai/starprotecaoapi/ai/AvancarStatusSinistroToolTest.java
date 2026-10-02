package br.com.starprotecaoai.starprotecaoapi.ai;

import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.AvancarStatusSinistroParams;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.AvancarStatusSinistroResult;
import br.com.starprotecaoai.starprotecaoapi.ai.application.tool.AvancarStatusSinistroTool;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.DataScope;
import br.com.starprotecaoai.starprotecaoapi.shared.domain.ScopeKind;
import br.com.starprotecaoai.starprotecaoapi.customer.domain.entity.Customer;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.entity.Sinistro;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.enums.SinistroStatus;
import br.com.starprotecaoai.starprotecaoapi.sinistro.domain.repository.SinistroRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/**
 * Draft de {@code avancar_status_sinistro}: espelha a máquina de estados + campos exigidos do
 * {@code SinistroService.updateStatus}, mas NUNCA commita — devolve rascunho ou recusa. Carga unit-scoped
 * (a tool é gestão-only, sem escopo de vendedor).
 */
@ExtendWith(MockitoExtension.class)
class AvancarStatusSinistroToolTest {

    @Mock SinistroRepository sinistroRepository;

    private static final UUID UNIT = UUID.randomUUID();
    private static final UUID SIN = UUID.randomUUID();

    private AvancarStatusSinistroTool tool() {
        return new AvancarStatusSinistroTool(sinistroRepository);
    }

    private DataScope scope() {
        return new DataScope(UUID.randomUUID(), UNIT, ScopeKind.UNIT, null);
    }

    /** Mock só do status — o suficiente para os ramos de recusa (não chegam a montar o draft). */
    private Sinistro sinistro(SinistroStatus status) {
        Sinistro s = mock(Sinistro.class);
        when(s.getStatus()).thenReturn(status);
        return s;
    }

    private void stubFound(Sinistro s) {
        when(sinistroRepository.findByIdAndUnitId(SIN, UNIT)).thenReturn(Optional.of(s));
    }

    /** Stubs extras acessados só quando o draft é montado (id/nº/associado). */
    private void stubDraftFields(Sinistro s) {
        when(s.getId()).thenReturn(SIN);
        when(s.getClaimNumber()).thenReturn("SIN-2026-0001");
        Customer c = mock(Customer.class);
        when(c.getName()).thenReturn("João Motorista");
        when(s.getCustomer()).thenReturn(c);
    }

    @Test
    void aprovarComValorGeraDraft() {
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);
        stubDraftFields(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "APROVADO", null, "5.000,00"));

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft().targetStatus()).isEqualTo("APROVADO");
        assertThat(r.draft().currentStatus()).isEqualTo("EM_ANALISE");
        assertThat(r.draft().approvedAmount()).isEqualByComparingTo("5000.00"); // parse pt-BR
        assertThat(r.draft().denialReason()).isNull();
        assertThat(r.draft().confirmVia()).isEqualTo("ChangeSinistroStatusDialog");
        assertThat(r.draft().claimNumber()).isEqualTo("SIN-2026-0001");
    }

    @Test
    void aprovarComMilharSoPontoParseiaCerto() {
        // Regressão do review Fable: "5.000" (ponto de milhar, sem decimal) valia 5,0 → deve valer 5000.
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);
        stubDraftFields(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "APROVADO", null, "R$ 5.000"));

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft().approvedAmount()).isEqualByComparingTo("5000");
    }

    @Test
    void aprovarComDecimalUsMantemValor() {
        // "5000.00" (ponto decimal US, 2 dígitos) NÃO pode virar 500000.
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);
        stubDraftFields(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "APROVADO", null, "5000.00"));

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft().approvedAmount()).isEqualByComparingTo("5000.00");
    }

    @Test
    void negarComMotivoGeraDraft() {
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);
        stubDraftFields(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "NEGADO", "Documentação inconsistente", null));

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft().denialReason()).isEqualTo("Documentação inconsistente");
        assertThat(r.draft().approvedAmount()).isNull();
    }

    @Test
    void aprovarSemValorRecusa() {
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "APROVADO", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
        assertThat(r.draft()).isNull();
    }

    @Test
    void negarSemMotivoRecusa() {
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubFound(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "NEGADO", "  ", null));

        assertThat(r.status()).isEqualTo("cannot_advance");
    }

    @Test
    void transicaoInvalidaRecusa() {
        Sinistro s = sinistro(SinistroStatus.ABERTO);
        stubFound(s);

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "PAGO", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
        assertThat(r.reason()).contains("ABERTO").contains("PAGO");
    }

    @Test
    void sinistroForaDoEscopoRecusa() {
        when(sinistroRepository.findByIdAndUnitId(SIN, UNIT)).thenReturn(Optional.empty());

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "EM_ANALISE", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
        assertThat(r.reason()).contains("escopo");
    }

    @Test
    void statusAlvoInvalidoRecusa() {
        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(SIN.toString(), "FINALIZADO", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
    }

    @Test
    void idInvalidoRecusa() {
        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams("nao-e-uuid", "EM_ANALISE", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
        verifyNoInteractions(sinistroRepository); // nem UUID nem nº: não consulta o banco
    }

    @Test
    void numeroDoSinistroResolvePorClaimNumber() {
        // Regressão do smoke: "aprova o SIN-2026-0012 com 3500" — o modelo passa o nº, não o UUID.
        Sinistro s = sinistro(SinistroStatus.EM_ANALISE);
        stubDraftFields(s);
        when(sinistroRepository.findByClaimNumberAndUnitId("SIN-2026-0012", UNIT)).thenReturn(Optional.of(s));

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams(" sin-2026-0012 ", "APROVADO", null, "3500"));

        assertThat(r.status()).isEqualTo("draft_ready");
        assertThat(r.draft().sinistroId()).isEqualTo(SIN.toString()); // o draft devolve o UUID p/ o PUT do front
        assertThat(r.draft().approvedAmount()).isEqualByComparingTo("3500");
        verify(sinistroRepository, never()).findByIdAndUnitId(any(), any());
    }

    @Test
    void numeroDoSinistroForaDoEscopoRecusa() {
        when(sinistroRepository.findByClaimNumberAndUnitId("SIN-2026-0099", UNIT)).thenReturn(Optional.empty());

        AvancarStatusSinistroResult r = (AvancarStatusSinistroResult) tool().execute(scope(),
                new AvancarStatusSinistroParams("SIN-2026-0099", "EM_ANALISE", null, null));

        assertThat(r.status()).isEqualTo("cannot_advance");
        assertThat(r.reason()).contains("escopo");
    }
}
