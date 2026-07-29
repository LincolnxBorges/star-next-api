package br.com.starprotecaoai.starprotecaoapi.account.application.service;

import br.com.starprotecaoai.starprotecaoapi.account.domain.repository.TenantRepository;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DataAccessResourceFailureException;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
class TenantCorsOriginRegistryTest {

    @Mock TenantRepository tenantRepository;

    @InjectMocks TenantCorsOriginRegistry registry;

    @Test
    void antesDoPrimeiroRefreshNaoPermiteNadaENaoQuebra() {
        assertThat(registry.size()).isZero();
        assertThat(registry.isAllowed("https://app.cliente.com.br")).isFalse();
        assertThat(registry.isAllowed(null)).isFalse();
    }

    @Test
    void montaOriginComPrefixoApp() {
        when(tenantRepository.findActiveCustomDomains())
                .thenReturn(List.of("cliente.com.br", "outro.com"));

        registry.refresh();

        assertThat(registry.isAllowed("https://app.cliente.com.br")).isTrue();
        assertThat(registry.isAllowed("https://app.outro.com")).isTrue();
        // domínio nu não entra
        assertThat(registry.isAllowed("https://cliente.com.br")).isFalse();
        // http também não
        assertThat(registry.isAllowed("http://app.cliente.com.br")).isFalse();
    }

    @Test
    void normalizaCaixaEspacoEPontoFinalDeduplicando() {
        when(tenantRepository.findActiveCustomDomains())
                .thenReturn(List.of("  CLIENTE.com.BR  ", "cliente.com.br.", "cliente.com.br"));

        registry.refresh();

        assertThat(registry.size()).isEqualTo(1);
        assertThat(registry.isAllowed("https://app.cliente.com.br")).isTrue();
    }

    @Test
    void descartaValoresInvalidosDoBanco() {
        // O banco é entrada não-confiável: a validação do DTO só cobre escritas futuras.
        // A vírgula é o caso mais perigoso — setAllowedOrigins quebra por vírgula internamente,
        // então "a,b" numa linha viraria DUAS origins liberadas.
        when(tenantRepository.findActiveCustomDomains()).thenReturn(java.util.Arrays.asList(
                "", "   ", "*", "*.evil.com", "evil.com/x", "a b.com", "http://x.com",
                "x.com:8080", "cliente.com,evil.com", "-x.com", "x-.com", "semponto", null));

        registry.refresh();

        assertThat(registry.size()).isZero();
    }

    @Test
    void falhaDaQueryPreservaOSnapshotAnterior() {
        when(tenantRepository.findActiveCustomDomains()).thenReturn(List.of("cliente.com.br"));
        registry.refresh();

        when(tenantRepository.findActiveCustomDomains())
                .thenThrow(new DataAccessResourceFailureException("banco fora do ar"));

        assertThatCode(registry::refresh).doesNotThrowAnyException();

        // Zerar aqui transformaria um blip de banco em incidente: todo cliente com domínio próprio
        // perderia o front até o refresh seguinte. Servir a lista antiga é o degradado correto.
        assertThat(registry.isAllowed("https://app.cliente.com.br")).isTrue();
        assertThat(registry.size()).isEqualTo(1);
    }

    @Test
    void listaVaziaEhRespostaLegitimaEEsvaziaAAllowlist() {
        when(tenantRepository.findActiveCustomDomains()).thenReturn(List.of("cliente.com.br"));
        registry.refresh();

        when(tenantRepository.findActiveCustomDomains()).thenReturn(List.of());
        registry.refresh();

        // Assimetria deliberada em relação ao teste acima: exceção é "não sei" (mantém),
        // lista vazia é "sei, e não há nenhum" (publica). Sem isso, tenant desativado
        // nunca perderia o CORS.
        assertThat(registry.size()).isZero();
        assertThat(registry.isAllowed("https://app.cliente.com.br")).isFalse();
    }

    @Test
    void loadOnStartupPopulaAAllowlist() {
        when(tenantRepository.findActiveCustomDomains()).thenReturn(List.of("cliente.com.br"));

        registry.loadOnStartup();

        assertThat(registry.isAllowed("https://app.cliente.com.br")).isTrue();
    }
}
