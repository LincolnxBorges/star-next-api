package br.com.starprotecaoai.starprotecaoapi;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Prova que a migration V41 criou o índice único parcial que garante no máximo UM endereço principal
 * por cliente (P1 da auditoria: sem essa constraint, uma corrida gerava >1 main e derrubava
 * getById/list com 500). Verifica a definição em pg_indexes (UNIQUE + predicado WHERE main).
 */
@SpringBootTest
@Import(TestcontainersConfiguration.class)
@ActiveProfiles("test")
class CustomerAddressMainIndexTest {

    @Autowired
    private JdbcTemplate jdbcTemplate;

    @Test
    void uniquePartialIndexOnMainAddressIsEnforced() {
        String indexDef = jdbcTemplate.queryForObject(
                "SELECT indexdef FROM pg_indexes WHERE indexname = 'idx_customer_addresses_one_main'",
                String.class);

        assertThat(indexDef).isNotNull();
        assertThat(indexDef).containsIgnoringCase("UNIQUE");
        assertThat(indexDef).containsIgnoringCase("customer_id");
        // parcial: só linhas com main = true
        assertThat(indexDef.toLowerCase()).contains("where main");
    }
}
