package br.com.starprotecaoai.starprotecaoapi;

import br.com.starprotecaoai.starprotecaoapi.shared.domain.NumberSequenceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.transaction.annotation.Transactional;

import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova o contador atômico do Fix #4 Parte B: nextValue incrementa sequencialmente por (tenant, escopo, ano)
 * e cada chave é independente. Substitui o MAX+1 read-then-write que causava race/409 espúrio.
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
@Transactional
class NumberSequenceRepositoryTest {

    @Autowired
    private NumberSequenceRepository repository;

    @Test
    void nextValue_incrementsSequentially_perKey_andKeysAreIndependent() {
        UUID tenant = UUID.randomUUID();

        // sequência nova começa em 1 e incrementa
        assertThat(repository.nextValue(tenant, "CONTRACT", 2026)).isEqualTo(1L);
        assertThat(repository.nextValue(tenant, "CONTRACT", 2026)).isEqualTo(2L);
        assertThat(repository.nextValue(tenant, "CONTRACT", 2026)).isEqualTo(3L);

        // escopo diferente é independente
        assertThat(repository.nextValue(tenant, "CLAIM", 2026)).isEqualTo(1L);

        // ano diferente é independente
        assertThat(repository.nextValue(tenant, "CONTRACT", 2027)).isEqualTo(1L);

        // tenant diferente é independente
        assertThat(repository.nextValue(UUID.randomUUID(), "CONTRACT", 2026)).isEqualTo(1L);
    }
}
