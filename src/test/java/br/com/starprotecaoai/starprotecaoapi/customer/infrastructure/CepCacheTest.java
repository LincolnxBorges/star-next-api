package br.com.starprotecaoai.starprotecaoapi.customer.infrastructure;

import br.com.starprotecaoai.starprotecaoapi.customer.application.dto.CepResponse;
import org.junit.jupiter.api.Test;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * O cache existe para proteger a ViaCep — com o endpoint público, quem a chama somos nós, de duas
 * máquinas, e um bloqueio do nosso IP de saída derruba o CEP para todos os tenants de uma vez.
 */
class CepCacheTest {

    private final CepResponse sorocaba =
            new CepResponse("18000-000", "Rua X", "Centro", "Sorocaba", "SP");

    @Test
    void semNadaGravadoOChamadorVaiAViaCep() {
        CepCache cache = new CepCache(100, Duration.ofHours(1));

        assertThat(cache.get("18000000")).isEmpty();
    }

    @Test
    void acertoGravadoEvitaANovaChamada() {
        CepCache cache = new CepCache(100, Duration.ofHours(1));
        cache.putFound("18000000", sorocaba);

        var hit = cache.get("18000000");
        assertThat(hit).isPresent();
        assertThat(hit.get()).contains(sorocaba);
    }

    /**
     * A metade que mais importa: o abuso previsível não é pedir o mesmo CEP mil vezes, é varrer
     * números de 8 dígitos — e quase nenhum existe. Sem cachear o negativo, justamente o caminho do
     * atacante bateria na ViaCep a cada requisição.
     */
    @Test
    void erroTambemEGravado_eSeDistingueDeNaoSaber() {
        CepCache cache = new CepCache(100, Duration.ofHours(1));
        cache.putNotFound("99999999");

        var hit = cache.get("99999999");
        assertThat(hit).as("sabemos a resposta").isPresent();
        assertThat(hit.get()).as("e a resposta é 'não existe'").isEmpty();
    }

    @Test
    void entradaExpiradaVoltaAConsultar() throws InterruptedException {
        CepCache cache = new CepCache(100, Duration.ofMillis(30));
        cache.putFound("18000000", sorocaba);

        Thread.sleep(60);

        assertThat(cache.get("18000000")).isEmpty();
        assertThat(cache.size()).as("a entrada morta é descartada na leitura").isZero();
    }

    /**
     * O teto não é otimização: a chave é escolhida por quem chama e o espaço tem 100 milhões de
     * valores. Sem limite, a mesma varredura que o cache negativo contém viraria consumo de heap.
     */
    @Test
    void tetoDeEntradasImpedeQueUmaVarreduraCresçaSemFim() {
        CepCache cache = new CepCache(3, Duration.ofHours(1));

        for (int i = 0; i < 50; i++) {
            cache.putNotFound(String.format("%08d", i));
        }

        assertThat(cache.size()).isEqualTo(3);
    }

    /** LRU de verdade: a leitura conta como uso, então o CEP quente sobrevive à varredura. */
    @Test
    void oCepMaisUsadoSobreviveAoDescarte() {
        CepCache cache = new CepCache(3, Duration.ofHours(1));
        cache.putFound("18000000", sorocaba);

        for (int i = 0; i < 10; i++) {
            cache.get("18000000");           // mantém quente
            cache.putNotFound(String.format("%08d", i));
        }

        assertThat(cache.get("18000000")).isPresent();
    }
}
